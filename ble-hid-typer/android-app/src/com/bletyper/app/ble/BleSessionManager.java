package com.bletyper.app.ble;

import android.bluetooth.BluetoothGatt;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Application-process singleton managing the active BLE HID typer session across screens
 * (Home status bar, Document typing page, and Settings).
 */
public final class BleSessionManager {

    public static final int TYPING_MODE_GBK = 1;
    public static final int TYPING_MODE_UNICODE = 2;

    public static int normalizeTypingMode(int mode) {
        return mode == TYPING_MODE_UNICODE ? TYPING_MODE_UNICODE : TYPING_MODE_GBK;
    }

    public enum ConnectionState {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        TYPING,
        ERROR
    }

    /**
     * Immutable view of the current BLE session state for thread-safe UI rendering.
     */
    public static final class SessionSnapshot {
        public final ConnectionState state;
        public final String deviceName;
        public final String deviceAddress;
        public final int sentChars;
        public final int totalChars;
        public final float typingProgress;
        public final String lastError;
        public final boolean stopRequested;
        public final int typingMode;

        public SessionSnapshot(
                ConnectionState state,
                String deviceName,
                String deviceAddress,
                int sentChars,
                int totalChars,
                String lastError,
                boolean stopRequested) {
            this(state, deviceName, deviceAddress, sentChars, totalChars, lastError, stopRequested, TYPING_MODE_GBK);
        }

        public SessionSnapshot(
                ConnectionState state,
                String deviceName,
                String deviceAddress,
                int sentChars,
                int totalChars,
                String lastError,
                boolean stopRequested,
                int typingMode) {
            this.state = state != null ? state : ConnectionState.DISCONNECTED;
            this.deviceName = deviceName != null ? deviceName : "";
            this.deviceAddress = deviceAddress != null ? deviceAddress : "";
            this.sentChars = Math.max(0, sentChars);
            this.totalChars = Math.max(0, totalChars);
            this.typingProgress = this.totalChars > 0
                    ? Math.min(1f, (float) this.sentChars / (float) this.totalChars)
                    : 0f;
            this.lastError = lastError != null ? lastError : "";
            this.stopRequested = stopRequested;
            this.typingMode = normalizeTypingMode(typingMode);
        }

        public boolean isConnected() {
            return state == ConnectionState.CONNECTED || state == ConnectionState.TYPING;
        }

        public boolean isTyping() {
            return state == ConnectionState.TYPING;
        }

        public int getTypingProgressPercent() {
            return Math.round(typingProgress * 100f);
        }

        public int getTypingMode() {
            return typingMode;
        }
    }

    public interface Listener {
        void onBleSessionChanged(SessionSnapshot snapshot);
    }

    private static final BleSessionManager INSTANCE = new BleSessionManager();

    private BluetoothGatt gatt;
    private volatile ConnectionState state = ConnectionState.DISCONNECTED;
    private volatile String deviceName = "";
    private volatile String deviceAddress = "";
    private volatile int sentChars = 0;
    private volatile int totalChars = 0;
    private volatile String lastError = "";
    private volatile int typingMode = TYPING_MODE_GBK;
    private final AtomicBoolean stopTypingRequested = new AtomicBoolean(false);
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private BleSessionManager() {
    }

    public static BleSessionManager getInstance() {
        return INSTANCE;
    }

    public synchronized BluetoothGatt getGatt() {
        return gatt;
    }

    public synchronized void setGatt(BluetoothGatt newGatt) {
        this.gatt = newGatt;
    }

    public ConnectionState getState() {
        return state;
    }

    public boolean isConnected() {
        ConnectionState s = this.state;
        return s == ConnectionState.CONNECTED || s == ConnectionState.TYPING;
    }

    public boolean isTyping() {
        return this.state == ConnectionState.TYPING;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public String getDeviceAddress() {
        return deviceAddress;
    }

    public int getSentChars() {
        return sentChars;
    }

    public int getTotalChars() {
        return totalChars;
    }

    public float getTypingProgress() {
        int total = totalChars;
        if (total <= 0) {
            return 0f;
        }
        return Math.min(1f, Math.max(0f, (float) sentChars / (float) total));
    }

    public int getTypingProgressPercent() {
        return Math.round(getTypingProgress() * 100f);
    }

    public String getLastError() {
        return lastError;
    }

    public int getTypingMode() {
        return typingMode;
    }

    public void updateTypingMode(int mode) {
        int normalized = normalizeTypingMode(mode);
        if (this.typingMode != normalized) {
            this.typingMode = normalized;
            notifyListeners();
        }
    }

    public void updateState(ConnectionState newState) {
        ConnectionState target = newState != null ? newState : ConnectionState.DISCONNECTED;
        if (target != ConnectionState.ERROR) {
            this.lastError = "";
        }
        if (target == ConnectionState.CONNECTED || target == ConnectionState.DISCONNECTED) {
            this.stopTypingRequested.set(false);
        }
        this.state = target;
        notifyListeners();
    }

    public void updateError(String errorMessage) {
        this.lastError = errorMessage != null ? errorMessage.trim() : "";
        this.state = ConnectionState.ERROR;
        notifyListeners();
    }

    public void updateDeviceInfo(String name, String address) {
        this.deviceName = name != null ? name.trim() : "";
        this.deviceAddress = address != null ? address.trim() : "";
        notifyListeners();
    }

    public void updateTypingProgress(int sent, int total) {
        int safeTotal = Math.max(0, total);
        int safeSent = Math.max(0, Math.min(sent, safeTotal));
        this.totalChars = safeTotal;
        this.sentChars = safeSent;
        notifyListeners();
    }

    public void resetTypingProgress() {
        this.sentChars = 0;
        this.totalChars = 0;
        this.stopTypingRequested.set(false);
        notifyListeners();
    }

    public void requestStopTyping() {
        this.stopTypingRequested.set(true);
        notifyListeners();
    }

    public void clearStopTypingRequest() {
        this.stopTypingRequested.set(false);
    }

    public boolean isStopTypingRequested() {
        return this.stopTypingRequested.get();
    }

    /**
     * Safely disconnects and closes the held {@link BluetoothGatt}, resets typing progress,
     * updates state to {@link ConnectionState#DISCONNECTED}, and notifies listeners.
     */
    public void disconnectAndClose() {
        BluetoothGatt toClose;
        synchronized (this) {
            toClose = this.gatt;
            this.gatt = null;
        }
        if (toClose != null) {
            try {
                toClose.disconnect();
            } catch (SecurityException ignored) {
            } catch (Exception ignored) {
            }
            try {
                toClose.close();
            } catch (SecurityException ignored) {
            } catch (Exception ignored) {
            }
        }
        this.sentChars = 0;
        this.totalChars = 0;
        this.lastError = "";
        this.stopTypingRequested.set(false);
        this.state = ConnectionState.DISCONNECTED;
        notifyListeners();
    }

    public SessionSnapshot getSnapshot() {
        return new SessionSnapshot(
                state,
                deviceName,
                deviceAddress,
                sentChars,
                totalChars,
                lastError,
                stopTypingRequested.get(),
                typingMode);
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public void clearListeners() {
        listeners.clear();
    }

    private void notifyListeners() {
        if (listeners.isEmpty()) {
            return;
        }
        SessionSnapshot snapshot = getSnapshot();
        for (Listener listener : listeners) {
            try {
                listener.onBleSessionChanged(snapshot);
            } catch (Exception ignored) {
                // Isolate listener failures
            }
        }
    }
}
