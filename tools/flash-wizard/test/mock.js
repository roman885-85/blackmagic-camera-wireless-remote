// Підставний navigator.serial: поводиться як у Chrome (замкнені потоки не закрити, запит порту — лише після натискання), байти йдуть в імітатор плати.
(() => {
  const send = o => globalThis.__sim(JSON.stringify(o));
  const b64 = u => { let s = ''; for (let i = 0; i < u.length; i += 8192) s += String.fromCharCode(...u.subarray(i, i + 8192)); return btoa(s); };
  const ports = {}, err = (m, n) => new DOMException(m, n);
  class SerialPortMock extends EventTarget {
    constructor(id, vid, pid) { super(); Object.assign(this, { id, vid, pid }); ports[id] = this; }
    getInfo() { return this.vid ? { usbVendorId: this.vid, usbProductId: this.pid } : {}; }
    async open(o) {
      if (!(o?.baudRate > 0)) throw new TypeError('baudRate');
      if (this.on) throw err("Failed to execute 'open' on 'SerialPort': The port is already open.", 'InvalidStateError');
      await 0; if (this.busy || this.gone) throw err("Failed to execute 'open' on 'SerialPort': Failed to open serial port.", 'NetworkError');
      this.on = true; this.dtr = this.rts = true; send({ id: this.id, op: 'open', baud: o.baudRate });
    }
    get readable() {
      if (!this.on || this.gone) return null;
      return this.rs ??= new ReadableStream({ start: c => { this.rc = c; }, cancel: () => { this.rs = this.rc = null; } });
    }
    get writable() {
      if (!this.on || this.gone) return null;
      return this.ws ??= new WritableStream({ write: async d => {
        if (this.gone) throw err('The device has been lost.', 'NetworkError');
        if (!ArrayBuffer.isView(d)) throw new TypeError('BufferSource'); send({ id: this.id, op: 'data', b: b64(new Uint8Array(d.buffer, d.byteOffset, d.byteLength)) });
      } });
    }
    async setSignals(s) {
      if (!this.on) throw err('The port is closed.', 'InvalidStateError'); if (this.gone) throw err('Failed to set control signals.', 'NetworkError');
      this.dtr = s.dataTerminalReady ?? this.dtr; this.rts = s.requestToSend ?? this.rts; send({ id: this.id, op: 'sig', dtr: this.dtr, rts: this.rts }); await 0;
    }
    async close() {
      if (!this.on) throw err('The port is already closed.', 'InvalidStateError');
      if (this.rs?.locked || this.ws?.locked) throw new TypeError('Cannot cancel a locked stream');
      await this.rs?.cancel().catch(() => {}); await this.ws?.abort().catch(() => {}); this.rs = this.rc = this.ws = null; this.on = false; if (!this.gone) send({ id: this.id, op: 'close' });
    }
    unplug() { this.gone = true; const e = () => err('The device has been lost.', 'NetworkError'); this.rc?.error(e()); this.rs = this.rc = null; }
  }
  const M = globalThis.__mock = { ports, log: [], pick: null, cancel: false, add: (id, vid = 0x1a86, pid = 0x7523) => new SerialPortMock(id, vid, pid) && id };
  globalThis.__rx = (id, s) => {
    const p = ports[id]; if (!p.on || p.gone) return; p.readable;
    if (s === null) { p.rc.error(err('Break', 'BreakError')); p.rs = p.rc = null; return; }
    p.rc.enqueue(Uint8Array.from(atob(s), c => c.charCodeAt(0)));
  };
  if (!globalThis.__noserial) Object.defineProperty(navigator, 'serial', { configurable: true, value: { async requestPort(o = {}) {
    if (!navigator.userActivation.isActive) throw err('Must be handling a user gesture to show a permission request.', 'SecurityError');
    M.log.push(o); const p = ports[M.pick]; await new Promise(r => setTimeout(r, 20));
    if (M.cancel || !p || (o.filters?.length && !o.filters.some(f => f.usbVendorId === p.vid))) throw err('No port selected by the user.', 'NotFoundError');
    return p;
  }, async getPorts() { return Object.values(ports); } } }); else delete Navigator.prototype.serial;
})();
