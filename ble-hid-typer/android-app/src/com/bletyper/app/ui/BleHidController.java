package com.bletyper.app.ui;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import com.bletyper.app.ble.BleDeviceMatcher;
import com.bletyper.app.ble.BleSessionManager;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * BLE HID typer protocol controller synchronized with {@link BleSessionManager}.
 * Supports multi-board medpulse～HID hardware (ESP32-S3, Pico W, nRF52840, etc.) via
 * shared primary service UUID or legacy NUS GATT protocol (CMD_BEGIN..CMD_SET_MODE).
 */
public final class BleHidController {

    private static final UUID SHARED_SERVICE_UUID = UUID.fromString(BleDeviceMatcher.SHARED_SERVICE_UUID);
    private static final UUID SHARED_RX_CHAR_UUID = UUID.fromString(BleDeviceMatcher.SHARED_RX_CHAR_UUID);
    private static final UUID SHARED_TX_CHAR_UUID = UUID.fromString(BleDeviceMatcher.SHARED_TX_CHAR_UUID);
    private static final UUID LEGACY_SERVICE_UUID = UUID.fromString(BleDeviceMatcher.LEGACY_NUS_SERVICE_UUID);
    private static final UUID LEGACY_RX_CHAR_UUID = UUID.fromString(BleDeviceMatcher.LEGACY_NUS_RX_CHAR_UUID);
    private static final UUID LEGACY_TX_CHAR_UUID = UUID.fromString(BleDeviceMatcher.LEGACY_NUS_TX_CHAR_UUID);
    private static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    public static final class DiscoveredDevice {
        public final BluetoothDevice device;
        public final String displayName;
        public final String address;
        public final int rssi;
        public final boolean matchedByUuid;

        public DiscoveredDevice(BluetoothDevice device, String displayName, String address,
                                int rssi, boolean matchedByUuid) {
            this.device = device;
            this.displayName = displayName;
            this.address = address;
            this.rssi = rssi;
            this.matchedByUuid = matchedByUuid;
        }
    }

    public interface ScanDeviceListener {
        void onDiscoveredDevicesChanged(List<DiscoveredDevice> devices);
    }

    private static final byte CMD_BEGIN = 0x01;
    private static final byte CMD_CHUNK = 0x02;
    private static final byte CMD_COMMIT = 0x03;
    private static final byte CMD_STOP = 0x04;
    private static final byte CMD_STATUS = 0x05;
    private static final byte CMD_SET_NAME = 0x06;
    private static final byte CMD_SET_MODE = 0x07;

    private static final String PREFS_NAME = "ble_typer_hid_prefs";
    private static final String KEY_TYPING_MODE = "typing_mode";

    public interface HardwareStatusListener {
        void onHardwareStatus(int usbReady, int numLockOn, String lcdName, String toastMsg);
    }

    public interface TypingEventListener {
        void onTypingProgress(long batchId, int done, int total);
        void onTypingCompleted(long batchId, int typedChars);
        void onTypingStopped(long batchId, int done, int total);
        void onTypingError(long batchId, String message);
    }

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final BleSessionManager session = BleSessionManager.getInstance();
    private final Object writeLock = new Object();
    private final Object batchLock = new Object();
    private final AtomicLong typingBatchSeq = new AtomicLong(0L);
    private volatile long activeTypingBatchId = 0L;
    private final CopyOnWriteArrayList<TypingEventListener> typingListeners = new CopyOnWriteArrayList<>();

    private BluetoothAdapter btAdapter;
    private BluetoothLeScanner scanner;
    private BluetoothGattCharacteristic rxChar;
    private BluetoothGattCharacteristic txChar;

    private volatile boolean scanning = false;
    private volatile boolean sending = false;
    private volatile int chunkPayloadSize = 18;
    private volatile CountDownLatch writeLatch;
    private volatile int speedLevel = 2;
    private volatile int typingMode = BleSessionManager.TYPING_MODE_GBK;
    private volatile int usbStatus = -1;
    private volatile int numLockStatus = -1;
    private volatile String lcdName = "DEEPSEEK";
    private HardwareStatusListener statusListener;
    private ScanDeviceListener scanDeviceListener;
    private final Object scanLock = new Object();
    private final Map<String, DiscoveredDevice> discoveredDevices = new LinkedHashMap<>();
    private Runnable autoConnectRunnable;
    private Runnable scanTimeoutRunnable;

    public BleHidController(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.typingMode = BleSessionManager.normalizeTypingMode(
                prefs.getInt(KEY_TYPING_MODE, BleSessionManager.TYPING_MODE_GBK));
        session.updateTypingMode(this.typingMode);
        BluetoothManager bm = (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) {
            this.btAdapter = bm.getAdapter();
        }
    }

    public void setHardwareStatusListener(HardwareStatusListener listener) {
        this.statusListener = listener;
    }

    public void setScanDeviceListener(ScanDeviceListener listener) {
        this.scanDeviceListener = listener;
        notifyDiscoveredDevicesChanged();
    }

    public List<DiscoveredDevice> getDiscoveredDevices() {
        synchronized (scanLock) {
            return Collections.unmodifiableList(new ArrayList<>(discoveredDevices.values()));
        }
    }

    private void notifyDiscoveredDevicesChanged() {
        ScanDeviceListener listener = scanDeviceListener;
        if (listener == null) return;
        List<DiscoveredDevice> snapshot = getDiscoveredDevices();
        mainHandler.post(() -> listener.onDiscoveredDevicesChanged(snapshot));
    }

    public void addTypingEventListener(TypingEventListener listener) {
        if (listener != null && !typingListeners.contains(listener)) {
            typingListeners.add(listener);
        }
    }

    public void removeTypingEventListener(TypingEventListener listener) {
        if (listener != null) {
            typingListeners.remove(listener);
        }
    }

    private boolean hasLiveBleTransport() {
        return session.getGatt() != null && rxChar != null && session.isConnected();
    }

    private void restoreConnectedIfAlive() {
        if (hasLiveBleTransport()) {
            session.updateState(BleSessionManager.ConnectionState.CONNECTED);
        }
    }

    private long consumeActiveBatchId() {
        synchronized (batchLock) {
            long id = activeTypingBatchId;
            activeTypingBatchId = 0L;
            return id;
        }
    }

    private boolean consumeMatchingBatchId(long expectedBatchId) {
        if (expectedBatchId <= 0L) return false;
        synchronized (batchLock) {
            if (activeTypingBatchId == expectedBatchId) {
                activeTypingBatchId = 0L;
                return true;
            }
            return false;
        }
    }

    private void notifyTypingProgress(long batchId, int done, int total) {
        if (typingListeners.isEmpty()) return;
        mainHandler.post(() -> {
            for (TypingEventListener l : typingListeners) {
                try {
                    l.onTypingProgress(batchId, done, total);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void notifyTypingCompleted(long batchId, int typedChars) {
        if (typingListeners.isEmpty()) return;
        mainHandler.post(() -> {
            for (TypingEventListener l : typingListeners) {
                try {
                    l.onTypingCompleted(batchId, typedChars);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void notifyTypingStopped(long batchId, int done, int total) {
        if (typingListeners.isEmpty()) return;
        mainHandler.post(() -> {
            for (TypingEventListener l : typingListeners) {
                try {
                    l.onTypingStopped(batchId, done, total);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void notifyTypingError(long batchId, String message) {
        if (typingListeners.isEmpty()) return;
        final String safeMsg = (message == null || message.trim().isEmpty()) ? "打字过程出错" : message.trim();
        mainHandler.post(() -> {
            for (TypingEventListener l : typingListeners) {
                try {
                    l.onTypingError(batchId, safeMsg);
                } catch (Exception ignored) {
                }
            }
        });
    }

    public boolean isScanning() {
        return scanning;
    }

    public boolean isConnected() {
        return session.isConnected();
    }

    public boolean isBusyTyping() {
        return sending || session.isTyping();
    }

    public int getSpeedLevel() {
        return speedLevel;
    }

    public void setSpeedLevel(int level) {
        if (level >= 1 && level <= 3) {
            this.speedLevel = level;
        }
    }

    public String getSpeedLabel() {
        switch (speedLevel) {
            case 1:
                return "极速";
            case 3:
                return "稳妥";
            default:
                return "标准";
        }
    }

    public int getTypingMode() {
        return typingMode;
    }

    public String getTypingModeLabel() {
        return typingMode == BleSessionManager.TYPING_MODE_UNICODE
                ? "Unicode (Word / Win11记事本)"
                : "GBK (医院HIS / 传统记事本)";
    }

    public void setTypingMode(int mode) {
        int normalized = BleSessionManager.normalizeTypingMode(mode);
        this.typingMode = normalized;
        prefs.edit().putInt(KEY_TYPING_MODE, normalized).apply();
        session.updateTypingMode(normalized);
        if (isConnected()) {
            new Thread(() -> writePacketSync(new byte[]{CMD_SET_MODE, (byte) normalized}), "BleSetMode").start();
        }
    }

    public int getChunkPayloadSize() {
        return chunkPayloadSize;
    }

    public int getUsbStatus() {
        return usbStatus;
    }

    public int getNumLockStatus() {
        return numLockStatus;
    }

    public String getLcdName() {
        return lcdName;
    }

    public void startScanAndConnect(AppCoordinator coordinator) {
        if (scanning || isConnected()) return;
        if (btAdapter == null || !btAdapter.isEnabled()) {
            coordinator.toast("请先开启手机蓝牙");
            return;
        }
        coordinator.requestBlePermissions(() -> {
            scanner = btAdapter.getBluetoothLeScanner();
            if (scanner == null) {
                coordinator.toast("当前设备不支持低功耗蓝牙扫描");
                return;
            }
            synchronized (scanLock) {
                discoveredDevices.clear();
            }
            notifyDiscoveredDevicesChanged();
            cancelScanTimers();
            scanning = true;
            session.updateState(BleSessionManager.ConnectionState.CONNECTING);
            try {
                scanner.startScan(scanCallback);
            } catch (SecurityException e) {
                scanning = false;
                session.updateState(BleSessionManager.ConnectionState.DISCONNECTED);
                coordinator.toast("缺少蓝牙扫描权限");
                return;
            }
            scanTimeoutRunnable = () -> {
                if (scanning) {
                    stopScan();
                    if (!isConnected()) {
                        session.updateState(BleSessionManager.ConnectionState.DISCONNECTED);
                        List<DiscoveredDevice> found = getDiscoveredDevices();
                        if (found.isEmpty()) {
                            coordinator.toast("未发现 medpulse～HID 硬件打字机，请确认开发板已通电");
                        } else {
                            coordinator.toast("已发现 " + found.size() + " 台硬件打字机，请在列表中点选连接");
                        }
                    }
                }
            };
            mainHandler.postDelayed(scanTimeoutRunnable, 10000);
        });
    }

    private void cancelScanTimers() {
        if (autoConnectRunnable != null) {
            mainHandler.removeCallbacks(autoConnectRunnable);
            autoConnectRunnable = null;
        }
        if (scanTimeoutRunnable != null) {
            mainHandler.removeCallbacks(scanTimeoutRunnable);
            scanTimeoutRunnable = null;
        }
    }

    public void stopScan() {
        cancelScanTimers();
        if (scanning && scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (SecurityException ignored) {
            }
        }
        scanning = false;
    }

    public void connectToDiscoveredDevice(DiscoveredDevice target) {
        if (target == null || target.device == null) return;
        stopScan();
        session.updateDeviceInfo(target.displayName, target.address);
        session.updateState(BleSessionManager.ConnectionState.CONNECTING);
        connectToDevice(target.device);
    }

    public void disconnect() {
        stopScan();
        synchronized (scanLock) {
            discoveredDevices.clear();
        }
        notifyDiscoveredDevicesChanged();
        consumeActiveBatchId();
        sending = false;
        rxChar = null;
        txChar = null;
        CountDownLatch l = writeLatch;
        if (l != null) l.countDown();
        session.disconnectAndClose();
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (result == null) return;
            BluetoothDevice dev = result.getDevice();
            if (dev == null) return;
            String name = null;
            try {
                name = dev.getName();
            } catch (SecurityException ignored) {
            }
            ScanRecord record = result.getScanRecord();
            if ((name == null || name.trim().isEmpty()) && record != null) {
                name = record.getDeviceName();
            }
            List<String> serviceUuids = new ArrayList<>();
            if (record != null) {
                List<ParcelUuid> parcelUuids = record.getServiceUuids();
                if (parcelUuids != null) {
                    for (ParcelUuid pu : parcelUuids) {
                        if (pu != null && pu.getUuid() != null) {
                            serviceUuids.add(pu.getUuid().toString());
                        }
                    }
                }
                Map<ParcelUuid, byte[]> serviceData = record.getServiceData();
                if (serviceData != null) {
                    for (ParcelUuid pu : serviceData.keySet()) {
                        if (pu != null && pu.getUuid() != null) {
                            serviceUuids.add(pu.getUuid().toString());
                        }
                    }
                }
            }

            if (!BleDeviceMatcher.matches(name, serviceUuids)) {
                return;
            }

            String address = dev.getAddress() != null ? dev.getAddress() : "";
            String displayName = BleDeviceMatcher.formatDisplayName(name, address);
            boolean matchedByUuid = BleDeviceMatcher.hasSupportedServiceUuid(serviceUuids);
            DiscoveredDevice entry = new DiscoveredDevice(dev, displayName, address, result.getRssi(), matchedByUuid);

            int totalCount;
            boolean isFirstDiscovery;
            synchronized (scanLock) {
                boolean wasEmpty = discoveredDevices.isEmpty();
                discoveredDevices.put(address.isEmpty() ? displayName : address, entry);
                totalCount = discoveredDevices.size();
                isFirstDiscovery = wasEmpty && totalCount == 1;
            }
            notifyDiscoveredDevicesChanged();

            if (isFirstDiscovery) {
                autoConnectRunnable = () -> {
                    if (!scanning || isConnected()) return;
                    List<DiscoveredDevice> current = getDiscoveredDevices();
                    if (current.size() == 1) {
                        connectToDiscoveredDevice(current.get(0));
                    }
                };
                mainHandler.postDelayed(autoConnectRunnable, 1500);
            } else if (totalCount > 1 && autoConnectRunnable != null) {
                mainHandler.removeCallbacks(autoConnectRunnable);
                autoConnectRunnable = null;
            }
        }
    };

    private void connectToDevice(BluetoothDevice device) {
        try {
            BluetoothGatt g;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                g = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
            } else {
                g = device.connectGatt(appContext, false, gattCallback);
            }
            session.setGatt(g);
        } catch (SecurityException e) {
            session.updateError("缺少蓝牙连接权限");
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                session.setGatt(g);
                try {
                    g.requestMtu(240);
                } catch (SecurityException ignored) {
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                long abortedBatch = consumeActiveBatchId();
                boolean wasTyping = sending || session.isTyping() || abortedBatch > 0L;
                sending = false;
                rxChar = null;
                txChar = null;
                CountDownLatch l = writeLatch;
                if (l != null) l.countDown();
                session.disconnectAndClose();
                if (wasTyping) {
                    notifyTypingError(abortedBatch, "蓝牙打字机连接已断开");
                }
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            chunkPayloadSize = Math.max(18, Math.min(180, mtu - 5));
            try {
                g.discoverServices();
            } catch (SecurityException ignored) {
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) return;
            BluetoothGattService srv = resolvePrimaryService(g);
            if (srv == null) return;
            rxChar = resolveRxCharacteristic(srv);
            txChar = resolveTxCharacteristic(srv, rxChar);
            if (rxChar == null || txChar == null) return;
            try {
                g.setCharacteristicNotification(txChar, true);
                BluetoothGattDescriptor cccd = txChar.getDescriptor(CCCD_UUID);
                if (cccd != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    } else {
                        cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        g.writeDescriptor(cccd);
                    }
                }
            } catch (SecurityException ignored) {
            }
            session.updateTypingMode(typingMode);
            session.updateState(BleSessionManager.ConnectionState.CONNECTED);
            mainHandler.postDelayed(() -> new Thread(() -> {
                writePacketSync(new byte[]{CMD_SET_MODE, (byte) typingMode});
                writePacketSync(new byte[]{CMD_STATUS});
            }, "BleConnectSync").start(), 250);
        }

        private BluetoothGattService resolvePrimaryService(BluetoothGatt g) {
            BluetoothGattService srv = g.getService(SHARED_SERVICE_UUID);
            if (srv != null) return srv;
            srv = g.getService(LEGACY_SERVICE_UUID);
            if (srv != null) return srv;
            List<BluetoothGattService> services = g.getServices();
            if (services != null) {
                for (BluetoothGattService candidate : services) {
                    if (candidate != null && candidate.getUuid() != null
                            && BleDeviceMatcher.isSupportedServiceUuid(candidate.getUuid().toString())) {
                        return candidate;
                    }
                }
            }
            return null;
        }

        private BluetoothGattCharacteristic resolveRxCharacteristic(BluetoothGattService srv) {
            BluetoothGattCharacteristic c = srv.getCharacteristic(LEGACY_RX_CHAR_UUID);
            if (c != null) return c;
            c = srv.getCharacteristic(SHARED_RX_CHAR_UUID);
            if (c != null) return c;
            List<BluetoothGattCharacteristic> chars = srv.getCharacteristics();
            if (chars != null) {
                for (BluetoothGattCharacteristic cand : chars) {
                    int props = cand.getProperties();
                    if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                            || (props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                        return cand;
                    }
                }
            }
            return null;
        }

        private BluetoothGattCharacteristic resolveTxCharacteristic(
                BluetoothGattService srv, BluetoothGattCharacteristic rx) {
            BluetoothGattCharacteristic c = srv.getCharacteristic(LEGACY_TX_CHAR_UUID);
            if (c != null) return c;
            c = srv.getCharacteristic(SHARED_TX_CHAR_UUID);
            if (c != null) return c;
            List<BluetoothGattCharacteristic> chars = srv.getCharacteristics();
            if (chars != null) {
                for (BluetoothGattCharacteristic cand : chars) {
                    if (rx != null && cand.getUuid().equals(rx.getUuid())) continue;
                    int props = cand.getProperties();
                    if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                            || (props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                        return cand;
                    }
                }
                for (BluetoothGattCharacteristic cand : chars) {
                    int props = cand.getProperties();
                    if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                            || (props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                        return cand;
                    }
                }
            }
            return null;
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            CountDownLatch l = writeLatch;
            if (l != null) l.countDown();
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v != null) handleNotifyBytes(v);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (value != null) handleNotifyBytes(value);
        }
    };

    private boolean writePacketSync(byte[] data) {
        synchronized (writeLock) {
            BluetoothGatt g = session.getGatt();
            if (!isConnected() || g == null || rxChar == null) return false;
            writeLatch = new CountDownLatch(1);
            boolean ok;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ok = g.writeCharacteristic(rxChar, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                            == android.bluetooth.BluetoothStatusCodes.SUCCESS;
                } else {
                    rxChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                    rxChar.setValue(data);
                    ok = g.writeCharacteristic(rxChar);
                }
            } catch (SecurityException e) {
                return false;
            }
            if (!ok) return false;
            try {
                writeLatch.await(1500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return false;
            }
            return hasLiveBleTransport();
        }
    }

    public void sendCustomName(String name, AppCoordinator coordinator) {
        if (name == null || name.trim().isEmpty()) return;
        String clean = name.trim();
        byte[] nb = clean.getBytes(StandardCharsets.US_ASCII);
        byte[] pkt = new byte[nb.length + 1];
        pkt[0] = CMD_SET_NAME;
        System.arraycopy(nb, 0, pkt, 1, nb.length);
        new Thread(() -> {
            boolean ok = writePacketSync(pkt);
            if (ok) lcdName = clean;
            coordinator.runOnUi(() -> coordinator.toast(ok ? "已更新屏幕名称：" + clean : "更新失败，请确认设备已连接"));
        }, "BleSetName").start();
    }

    public long startSendText(String content, AppCoordinator coordinator) {
        if (!hasLiveBleTransport()) {
            coordinator.toast("蓝牙打字机未连接");
            notifyTypingError(0L, "蓝牙打字机未连接");
            return 0L;
        }
        if (content == null || content.isEmpty()) {
            coordinator.toast("待发送内容为空");
            notifyTypingError(0L, "待发送内容为空");
            return 0L;
        }
        byte[] utf8 = content.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > 32 * 1024) {
            coordinator.toast("文本超过 32KB 上限，请分段发送");
            notifyTypingError(0L, "文本超过 32KB 上限，请分段发送");
            return 0L;
        }

        final long batchId = typingBatchSeq.incrementAndGet();
        synchronized (batchLock) {
            activeTypingBatchId = batchId;
        }
        sending = true;
        session.clearStopTypingRequest();
        session.updateTypingProgress(0, content.length());
        session.updateState(BleSessionManager.ConnectionState.TYPING);

        new Thread(() -> {
            try {
                if (!writePacketSync(new byte[]{CMD_BEGIN, (byte) speedLevel, (byte) typingMode})) {
                    throw new RuntimeException("起始帧写入失败");
                }
                int step = chunkPayloadSize;
                for (int offset = 0; offset < utf8.length; offset += step) {
                    if (session.isStopTypingRequested() || activeTypingBatchId != batchId) {
                        if (hasLiveBleTransport()) {
                            writePacketSync(new byte[]{CMD_STOP});
                        }
                        sending = false;
                        restoreConnectedIfAlive();
                        if (consumeMatchingBatchId(batchId)) {
                            notifyTypingStopped(batchId, 0, content.length());
                        }
                        return;
                    }
                    int len = Math.min(step, utf8.length - offset);
                    byte[] pkt = new byte[len + 1];
                    pkt[0] = CMD_CHUNK;
                    System.arraycopy(utf8, offset, pkt, 1, len);
                    if (!writePacketSync(pkt)) {
                        throw new RuntimeException("分包写入失败");
                    }
                    int approxChars = Math.min(content.length(),
                            (int) (((long) (offset + len) * content.length()) / utf8.length));
                    session.updateTypingProgress(approxChars, content.length());
                }
                if (!writePacketSync(new byte[]{CMD_COMMIT})) {
                    throw new RuntimeException("提交帧写入失败");
                }
                sending = false;
            } catch (Exception e) {
                sending = false;
                restoreConnectedIfAlive();
                if (consumeMatchingBatchId(batchId)) {
                    String err = "发送失败：" + e.getMessage();
                    coordinator.runOnUi(() -> coordinator.toast(err));
                    notifyTypingError(batchId, err);
                }
            }
        }, "BleSendText").start();
        return batchId;
    }

    public void sendStopCommand() {
        consumeActiveBatchId();
        session.requestStopTyping();
        sending = false;
        new Thread(() -> {
            if (hasLiveBleTransport()) {
                writePacketSync(new byte[]{CMD_STOP});
            }
            restoreConnectedIfAlive();
        }, "BleStop").start();
    }

    private void handleNotifyBytes(byte[] bytes) {
        try {
            JSONObject obj = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            String state = obj.optString("s", "");
            int usb = obj.optInt("usb", 1);
            int num = obj.optInt("num", 1);
            int done = obj.optInt("done", 0);
            int total = obj.optInt("total", 0);
            String name = obj.optString("name", "");
            String msg = obj.optString("msg", "");

            usbStatus = usb;
            numLockStatus = num;
            if (!name.isEmpty()) lcdName = name;
            if (obj.has("mode")) {
                int reportedMode = obj.optInt("mode", -1);
                if (reportedMode == BleSessionManager.TYPING_MODE_GBK
                        || reportedMode == BleSessionManager.TYPING_MODE_UNICODE) {
                    typingMode = reportedMode;
                    prefs.edit().putInt(KEY_TYPING_MODE, reportedMode).apply();
                    session.updateTypingMode(reportedMode);
                }
            }

            String toastMsg = null;
            if ("typing".equals(state)) {
                long batchId = activeTypingBatchId;
                if (batchId > 0L && hasLiveBleTransport()) {
                    session.updateTypingProgress(done, total);
                    session.updateState(BleSessionManager.ConnectionState.TYPING);
                    notifyTypingProgress(batchId, done, total);
                }
            } else if ("done".equals(state)) {
                long batchId = consumeActiveBatchId();
                sending = false;
                session.updateTypingProgress(total, total);
                restoreConnectedIfAlive();
                if (batchId > 0L) {
                    toastMsg = "病历输入完成（共 " + done + " 字）";
                    notifyTypingCompleted(batchId, done);
                }
            } else if ("stopped".equals(state)) {
                long batchId = consumeActiveBatchId();
                sending = false;
                restoreConnectedIfAlive();
                if (batchId > 0L) {
                    toastMsg = "已停止打字（已完成 " + done + "/" + total + " 字）";
                    notifyTypingStopped(batchId, done, total);
                }
            } else if ("error".equals(state)) {
                long batchId = consumeActiveBatchId();
                sending = false;
                restoreConnectedIfAlive();
                if (batchId > 0L) {
                    toastMsg = msg.isEmpty() ? "打字过程出错" : msg;
                    notifyTypingError(batchId, toastMsg);
                }
            }

            final String finalToast = toastMsg;
            HardwareStatusListener listener = statusListener;
            if (listener != null) {
                mainHandler.post(() -> listener.onHardwareStatus(usb, num, lcdName, finalToast));
            }
        } catch (Exception ignored) {
        }
    }
}
