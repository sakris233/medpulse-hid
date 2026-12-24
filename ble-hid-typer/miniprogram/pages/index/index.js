const TARGET_NAME = 'BLE-Typer-S3';
const SERVICE_UUID = '6E400001-B5A3-F393-E0A9-E50E24DCCA9E';
const RX_CHAR_UUID = '6E400002-B5A3-F393-E0A9-E50E24DCCA9E';
const TX_CHAR_UUID = '6E400003-B5A3-F393-E0A9-E50E24DCCA9E';

const CMD_BEGIN = 0x01;
const CMD_CHUNK = 0x02;
const CMD_COMMIT = 0x03;
const CMD_STOP = 0x04;
const CMD_STATUS = 0x05;
const CMD_SET_NAME = 0x06;

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

// Pure JS UTF-8 encoder (compatible with all WeChat Mini Program runtimes)
function encodeUtf8(str) {
  const bytes = [];
  for (let i = 0; i < str.length; i++) {
    let cp = str.charCodeAt(i);
    if (cp >= 0xd800 && cp <= 0xdbff && i + 1 < str.length) {
      const next = str.charCodeAt(i + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        cp = ((cp - 0xd800) << 10) + (next - 0xdc00) + 0x10000;
        i++;
      }
    }
    if (cp <= 0x7f) {
      bytes.push(cp);
    } else if (cp <= 0x7ff) {
      bytes.push(0xc0 | (cp >> 6), 0x80 | (cp & 0x3f));
    } else if (cp <= 0xffff) {
      bytes.push(0xe0 | (cp >> 12), 0x80 | ((cp >> 6) & 0x3f), 0x80 | (cp & 0x3f));
    } else {
      bytes.push(
        0xf0 | (cp >> 18),
        0x80 | ((cp >> 12) & 0x3f),
        0x80 | ((cp >> 6) & 0x3f),
        0x80 | (cp & 0x3f)
      );
    }
  }
  return new Uint8Array(bytes);
}

function decodeUtf8(buffer) {
  const bytes = new Uint8Array(buffer);
  let out = '';
  let i = 0;
  while (i < bytes.length) {
    const b0 = bytes[i++];
    if (b0 < 0x80) {
      out += String.fromCharCode(b0);
    } else if ((b0 & 0xe0) === 0xc0 && i < bytes.length) {
      const b1 = bytes[i++];
      out += String.fromCharCode(((b0 & 0x1f) << 6) | (b1 & 0x3f));
    } else if ((b0 & 0xf0) === 0xe0 && i + 1 < bytes.length) {
      const b1 = bytes[i++];
      const b2 = bytes[i++];
      out += String.fromCharCode(((b0 & 0x0f) << 12) | ((b1 & 0x3f) << 6) | (b2 & 0x3f));
    } else if ((b0 & 0xf8) === 0xf0 && i + 2 < bytes.length) {
      const b1 = bytes[i++];
      const b2 = bytes[i++];
      const b3 = bytes[i++];
      let cp = ((b0 & 0x07) << 18) | ((b1 & 0x3f) << 12) | ((b2 & 0x3f) << 6) | (b3 & 0x3f);
      cp -= 0x10000;
      out += String.fromCharCode(0xd800 + (cp >> 10), 0xdc00 + (cp & 0x3ff));
    }
  }
  return out;
}

Page({
  data: {
    connected: false,
    scanning: false,
    statusDetail: '点击右侧「连接」自动搜索开发板',
    usbReady: true,
    numLockOn: true,
    text: '',
    customName: 'DEEPSEEK',
    speed: 2,
    sending: false,
    typing: false,
    progress: 0,
    progressText: ''
  },

  deviceId: '',
  serviceId: '',
  rxCharId: '',
  txCharId: '',
  chunkPayloadSize: 18,
  abortSend: false,

  onUnload() {
    this.cleanupBle();
  },

  onTextInput(e) {
    this.setData({ text: e.detail.value });
  },

  onPaste() {
    wx.getClipboardData({
      success: (res) => {
        if (res.data) {
          this.setData({ text: res.data });
          wx.showToast({ title: '已粘贴', icon: 'success', duration: 1000 });
        } else {
          wx.showToast({ title: '剪贴板为空', icon: 'none' });
        }
      }
    });
  },

  onClear() {
    this.setData({ text: '', progress: 0, progressText: '' });
  },

  onSelectSpeed(e) {
    this.setData({ speed: Number(e.currentTarget.dataset.speed) });
  },

  onNameInput(e) {
    // Allow only English letters, numbers, space, '-', '_', '.'
    const cleaned = (e.detail.value || '')
      .replace(/[^a-zA-Z0-9 ._-]/g, '')
      .toUpperCase()
      .slice(0, 12);
    this.setData({ customName: cleaned });
  },

  async onSaveName() {
    if (!this.data.connected) return;
    const name = (this.data.customName || '').trim();
    if (!name) {
      wx.showToast({ title: '请输入英文或数字名字', icon: 'none' });
      return;
    }
    const nameBytes = encodeUtf8(name);
    const packet = new Uint8Array(nameBytes.length + 1);
    packet[0] = CMD_SET_NAME;
    packet.set(nameBytes, 1);
    try {
      await this.writeBytes(packet);
      wx.showToast({ title: '已更新屏幕名字', icon: 'success' });
    } catch (err) {
      wx.showToast({ title: '保存失败，请重试', icon: 'none' });
    }
  },

  async onConnect() {
    if (this.data.scanning || this.data.connected) return;
    this.setData({ scanning: true, statusDetail: '正在初始化蓝牙...' });

    try {
      await wx.openBluetoothAdapter();
    } catch (err) {
      this.setData({ scanning: false, statusDetail: '请先开启手机蓝牙并授予微信蓝牙权限' });
      wx.showToast({ title: '请打开手机蓝牙', icon: 'none' });
      return;
    }

    wx.onBLEConnectionStateChange((res) => {
      if (!res.connected && res.deviceId === this.deviceId) {
        this.setData({
          connected: false,
          sending: false,
          typing: false,
          statusDetail: '蓝牙连接已断开'
        });
      }
    });

    wx.onBLECharacteristicValueChange((res) => {
      this.handleNotify(res.value);
    });

    this.setData({ statusDetail: `正在搜索 ${TARGET_NAME}...` });

    const found = await new Promise((resolve) => {
      let resolved = false;
      const timer = setTimeout(() => {
        if (!resolved) {
          resolved = true;
          wx.stopBluetoothDevicesDiscovery({});
          resolve(null);
        }
      }, 10000);

      wx.onBluetoothDeviceFound((res) => {
        for (const dev of res.devices) {
          const name = dev.name || dev.localName || '';
          if (name.includes(TARGET_NAME)) {
            if (!resolved) {
              resolved = true;
              clearTimeout(timer);
              wx.stopBluetoothDevicesDiscovery({});
              resolve(dev);
            }
            return;
          }
        }
      });

      wx.startBluetoothDevicesDiscovery({
        services: [SERVICE_UUID],
        allowDuplicatesKey: false,
        fail: () => {
          // Fallback: scan without service filter
          wx.startBluetoothDevicesDiscovery({ allowDuplicatesKey: false });
        }
      });
    });

    if (!found) {
      this.setData({ scanning: false, statusDetail: '未找到 BLE-Typer-S3，请确认开发板已通电' });
      return;
    }

    this.setData({ statusDetail: '发现设备，正在建立连接...' });
    try {
      await wx.createBLEConnection({ deviceId: found.deviceId, timeout: 8000 });
      this.deviceId = found.deviceId;

      // Negotiate larger MTU (Android) or query system MTU (iOS)
      await this.negotiateMtu(found.deviceId);

      const srvRes = await wx.getBLEDeviceServices({ deviceId: found.deviceId });
      const targetSrv = srvRes.services.find(
        (s) => s.uuid.toUpperCase() === SERVICE_UUID
      );
      if (!targetSrv) throw new Error('未找到透传服务 UUID');
      this.serviceId = targetSrv.uuid;

      const charRes = await wx.getBLEDeviceCharacteristics({
        deviceId: found.deviceId,
        serviceId: this.serviceId
      });
      const rx = charRes.characteristics.find(
        (c) => c.uuid.toUpperCase() === RX_CHAR_UUID
      );
      const tx = charRes.characteristics.find(
        (c) => c.uuid.toUpperCase() === TX_CHAR_UUID
      );
      if (!rx || !tx) throw new Error('未找到读写特征值');
      this.rxCharId = rx.uuid;
      this.txCharId = tx.uuid;

      await wx.notifyBLECharacteristicValueChange({
        deviceId: this.deviceId,
        serviceId: this.serviceId,
        characteristicId: this.txCharId,
        state: true
      });

      this.setData({
        scanning: false,
        connected: true,
        statusDetail: `单包容量 ${this.chunkPayloadSize}B · 已就绪`
      });

      // Query initial USB & NumLock status
      await this.writeBytes(new Uint8Array([CMD_STATUS]));
    } catch (err) {
      this.setData({
        scanning: false,
        connected: false,
        statusDetail: `连接失败：${err.errMsg || err.message || '请重试'}`
      });
    }
  },

  async negotiateMtu(deviceId) {
    this.chunkPayloadSize = 18;
    try {
      await wx.setBLEMTU({ deviceId, mtu: 240 });
      this.chunkPayloadSize = 180;
      return;
    } catch (_) {
      // iOS does not support setBLEMTU; query negotiated MTU instead
    }
    try {
      const info = await wx.getBLEMTU({ deviceId });
      if (info && info.mtu && info.mtu > 23) {
        this.chunkPayloadSize = Math.min(180, info.mtu - 5);
      }
    } catch (_) {
      this.chunkPayloadSize = 18;
    }
  },

  onDisconnect() {
    this.cleanupBle();
    this.setData({
      connected: false,
      sending: false,
      typing: false,
      statusDetail: '已手动断开连接'
    });
  },

  cleanupBle() {
    if (this.deviceId) {
      wx.closeBLEConnection({ deviceId: this.deviceId });
      this.deviceId = '';
    }
    wx.closeBluetoothAdapter({});
  },

  writeBytes(uint8Arr) {
    const buffer = uint8Arr.buffer.slice(
      uint8Arr.byteOffset,
      uint8Arr.byteOffset + uint8Arr.byteLength
    );
    return new Promise((resolve, reject) => {
      wx.writeBLECharacteristicValue({
        deviceId: this.deviceId,
        serviceId: this.serviceId,
        characteristicId: this.rxCharId,
        value: buffer,
        writeType: 'writeNoResponse',
        success: resolve,
        fail: () => {
          // Fallback to default write with response
          wx.writeBLECharacteristicValue({
            deviceId: this.deviceId,
            serviceId: this.serviceId,
            characteristicId: this.rxCharId,
            value: buffer,
            success: resolve,
            fail: reject
          });
        }
      });
    });
  },

  async onSend() {
    const content = this.data.text;
    if (!this.data.connected || !content) return;

    const utf8 = encodeUtf8(content);
    if (utf8.length > 32 * 1024) {
      wx.showToast({ title: '文本超过 32KB 上限', icon: 'none' });
      return;
    }

    this.abortSend = false;
    this.setData({
      sending: true,
      typing: false,
      progress: 0,
      progressText: '正在通过蓝牙传输文本...'
    });

    try {
      // 1. BEGIN + speed
      await this.writeBytes(new Uint8Array([CMD_BEGIN, this.data.speed]));
      await sleep(25);

      // 2. CHUNKS
      const step = this.chunkPayloadSize;
      for (let offset = 0; offset < utf8.length; offset += step) {
        if (this.abortSend) {
          await this.writeBytes(new Uint8Array([CMD_STOP]));
          this.setData({ sending: false, progressText: '已取消发送' });
          return;
        }
        const slice = utf8.subarray(offset, Math.min(offset + step, utf8.length));
        const packet = new Uint8Array(slice.length + 1);
        packet[0] = CMD_CHUNK;
        packet.set(slice, 1);
        await this.writeBytes(packet);
        const pct = Math.min(99, Math.round(((offset + slice.length) * 100) / utf8.length));
        this.setData({ progress: pct, progressText: `蓝牙传输中 ${pct}%` });
        await sleep(16);
      }

      // 3. COMMIT
      await this.writeBytes(new Uint8Array([CMD_COMMIT]));
      this.setData({
        sending: false,
        typing: true,
        progress: 0,
        progressText: '已开始向电脑输入...'
      });
    } catch (err) {
      this.setData({
        sending: false,
        typing: false,
        progressText: `传输失败：${err.errMsg || '请重试'}`
      });
    }
  },

  async onStop() {
    this.abortSend = true;
    try {
      await this.writeBytes(new Uint8Array([CMD_STOP]));
    } catch (_) {}
    this.setData({ sending: false, typing: false, progressText: '已发送停止指令' });
  },

  handleNotify(arrayBuffer) {
    const raw = decodeUtf8(arrayBuffer);
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch (_) {
      return;
    }

    const patch = {};
    if (typeof msg.usb === 'number') patch.usbReady = msg.usb === 1;
    if (typeof msg.num === 'number') patch.numLockOn = msg.num === 1;
    if (typeof msg.name === 'string' && msg.name) patch.customName = msg.name;

    if (msg.s === 'typing') {
      const pct = msg.total > 0 ? Math.round((msg.done * 100) / msg.total) : 0;
      patch.typing = true;
      patch.progress = pct;
      patch.progressText = `正在打字 ${msg.done}/${msg.total}`;
    } else if (msg.s === 'done') {
      patch.typing = false;
      patch.progress = 100;
      patch.progressText = `输入完成（共 ${msg.done} 字）`;
      wx.showToast({ title: '打字完成', icon: 'success' });
    } else if (msg.s === 'stopped') {
      patch.typing = false;
      patch.progressText = `已停止（已完成 ${msg.done}/${msg.total} 字）`;
    } else if (msg.s === 'error') {
      patch.typing = false;
      patch.progressText = msg.msg || '发生错误';
      wx.showToast({ title: msg.msg || '打字出错', icon: 'none', duration: 2500 });
    }

    this.setData(patch);
  }
});
