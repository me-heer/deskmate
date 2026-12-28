// The commands and the `state` event are documented in src-tauri/src/ui.rs.
const { invoke } = window.__TAURI__.core;
const { listen } = window.__TAURI__.event;

const $ = (id) => document.getElementById(id);
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v));
const mix = (a, b, x) => a + (b - a) * x;
const smooth = (a, b, x) => {
  x = clamp((x - a) / (b - a));
  return x * x * (3 - 2 * x);
};
const angle = (a) => {
  a = (a + Math.PI / 2) % Math.PI;
  if (a < 0) a += Math.PI;
  return a - Math.PI / 2;
};

const calm = matchMedia("(prefers-reduced-motion: reduce)");
const dark = matchMedia("(prefers-color-scheme: dark)");
let reduce = calm.matches;

const canvas = $("field");
const ui = $("ui");
const qrBox = $("qr");
const titleEl = $("title");
const detailEl = $("detail");
const enabledEl = $("enabled");
const loginEl = $("open-at-login");
const phoneEl = $("phone");

function readColors() {
  const style = getComputedStyle(document.documentElement);
  const get = (name, fallback) => style.getPropertyValue(name).trim() || fallback;
  return {
    ink: get("--ink", "#000000"),
    loose: [
      get("--loose-1", "#2440f0"),
      get("--loose-2", "#ff4d3d"),
      get("--loose-3", "#f2ab00"),
      get("--loose-4", "#0a9a62"),
    ],
  };
}

/* The needles follow the Field reference in the kit's field/app.js. */
class Needles {
  constructor(canvas) {
    this.canvas = canvas;
    this.g = canvas.getContext("2d");
    this.w = 0;
    this.h = 0;
    this.dpr = 1;
    this.needles = [];
    this.mode = "waiting";
    this.time = 0;
    this.front = 0;
    this.wave = false;
    this.fresh = true;
    this.snapAngles = true;
    this.snapMask = true;
    this.maxR = 0;
    this.colors = readColors();
    this.touch = { px: 0, py: 0, z: 0, down: false };
  }

  targetKind(mode) {
    return mode === "on" ? 0 : mode === "off" ? 1 : 2;
  }

  setMode(mode, initial = false) {
    const kind = this.targetKind(mode);
    this.mode = mode;
    if (mode === "waiting") {
      this.touch.down = false;
      this.touch.z = 0;
    }
    if (initial) {
      for (const n of this.needles) {
        n.kind = kind;
        n.e = kind === 1 ? 1 : 0;
        n.v = 0;
      }
      this.wave = false;
      this.fresh = true;
      this.snapAngles = true;
      this.snapMask = true;
    } else if (reduce) {
      for (const n of this.needles) {
        n.kind = kind;
        n.v = 0;
      }
      this.wave = false;
      this.snapAngles = true;
      this.snapMask = true;
    } else {
      this.wave = true;
      this.front = 0;
    }
  }

  wind(n, t) {
    return (
      Math.sin(n.x * 0.011 + t * 0.32) * 1.1 +
      Math.sin(n.y * 0.013 - t * 0.24 + n.x * 0.004) * 1.0 +
      0.9 +
      (n.r - 0.5) * 0.35
    );
  }

  size(w, h, dpr) {
    if (this.w === w && this.h === h && this.dpr === dpr) return;
    const s = 19;
    const old = this.needles;
    this.w = w;
    this.h = h;
    this.dpr = dpr;
    this.canvas.width = Math.round(w * dpr);
    this.canvas.height = Math.round(h * dpr);
    const poleY = h * 0.235;
    const kind = this.targetKind(this.mode);
    const list = [];
    let i = 0;
    for (let y = s * 0.4, r = 0; y < h + s; y += s * 0.88, r++) {
      for (let x = (r % 2) * s * 0.5 - 2; x < w + s; x += s) {
        const o = old[i++];
        const n = {
          x,
          y,
          a: o ? o.a : 0,
          v: o ? o.v : 0,
          m: o ? o.m : 0,
          e: o ? o.e : kind === 1 ? 1 : 0,
          r: Math.sin(i * 91.7) * 0.5 + 0.5,
          kind: o ? o.kind : kind,
        };
        if (!o) {
          if (kind === 1) n.a = this.wind(n, this.time);
          else if (kind === 0) n.a = Math.atan2(y - poleY, x - w / 2);
          else n.a = 0;
        }
        list.push(n);
      }
    }
    this.needles = list;
    this.maxR = Math.hypot(w / 2, h / 2) + 30;
  }

  updateTouch(dt) {
    const T = this.touch;
    T.z += ((T.down ? 1 : 0) - T.z) * Math.min(1, dt * (T.down ? 16 : 7));
    if (Math.abs(T.z) < 0.01) T.z = 0;
  }

  draw(dt) {
    const { g, w, h, dpr } = this;
    const poleX = w / 2;
    const poleY = h * 0.235;
    const active = this.mode !== "waiting";

    if (active && !reduce) this.time += dt;
    if (this.wave) this.front += dt * 620;
    if (active && !reduce) this.updateTouch(dt);

    const rects = [];
    for (const el of document.querySelectorAll("[data-clear]")) {
      const b = el.getBoundingClientRect();
      rects.push([-99, b.top, w + 99, b.bottom]);
    }

    const paint = [[], [], [], [], []];
    const T = this.touch;
    for (const n of this.needles) {
      const dx = n.x - poleX;
      const dy = n.y - poleY;
      const r = Math.hypot(dx, dy) || 1;
      if (this.wave && this.front >= r) n.kind = this.targetKind(this.mode);
      const loose = n.kind === 1;
      const targetE = loose ? 1 : 0;
      if (this.fresh) n.e = targetE;
      else n.e += (targetE - n.e) * Math.min(1, dt * 7);

      let aim;
      if (loose) aim = this.wind(n, this.time);
      else if (n.kind === 2) aim = 0;
      else aim = Math.atan2(dy, dx);

      if (active && !reduce && T.z > 0.02) {
        const tx = n.x - T.px;
        const ty = n.y - T.py;
        const q = T.z * Math.exp(-(tx * tx + ty * ty) / 9000);
        if (q > 0.03) aim += angle(Math.atan2(ty, tx) + Math.PI / 2 - aim) * q;
      }

      if (this.fresh || this.snapAngles || reduce) {
        n.a = aim;
        n.v = 0;
      } else {
        const k = loose ? 26 : 130;
        n.v += (angle(aim - n.a) * k - n.v * 2 * Math.sqrt(k) * 0.62) * dt;
        n.a += n.v * dt;
      }

      let m = 1;
      for (const b of rects) {
        const ex = Math.max(b[0] - n.x, 0, n.x - b[2]);
        const ey = Math.max(b[1] - n.y, 0, n.y - b[3]);
        m = Math.min(m, smooth(6, 26, Math.hypot(ex, ey)));
      }
      m = Math.min(m, smooth(30, 46, r));
      if (this.fresh || this.snapMask) n.m = m;
      else n.m += (m - n.m) * Math.min(1, dt * 9);

      let len = mix(14.5, 13, n.e) * n.m;
      if (n.kind === 0 && n.e < 0.5) {
        len *= 0.72 + 0.28 * Math.sin(r * 0.06 - this.time * 3.2);
      }
      if (len < 3.5) continue;

      const c = (Math.cos(n.a) * len) / 2;
      const s = (Math.sin(n.a) * len) / 2;
      const z =
        Math.sin(n.x * 0.0125 + 1.7 + this.time * 0.07) +
        Math.sin(n.y * 0.0105 + n.x * 0.004 - this.time * 0.05) +
        (n.r - 0.5) * 0.5;
      const bucket = n.e < 0.5 ? 0 : 1 + clamp(Math.floor((z + 1.7) / 0.85), 0, 3);
      paint[bucket].push(n.x - c, n.y - s, n.x + c, n.y + s);
    }

    if (this.wave && this.front >= this.maxR) this.wave = false;
    this.fresh = false;
    this.snapAngles = false;
    this.snapMask = false;

    const colors = this.colors;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.clearRect(0, 0, w, h);
    g.lineCap = "round";
    const strokes = [colors.ink, ...colors.loose];
    for (let i = 0; i < strokes.length; i++) {
      const list = paint[i];
      if (!list.length) continue;
      g.strokeStyle = strokes[i];
      g.lineWidth = i ? 2.4 : 1.7;
      g.beginPath();
      for (let j = 0; j < list.length; j += 4) {
        g.moveTo(list[j], list[j + 1]);
        g.lineTo(list[j + 2], list[j + 3]);
      }
      g.stroke();
    }
    g.fillStyle = colors.ink;
    g.beginPath();
    g.arc(poleX, poleY, 11, 0, Math.PI * 2);
    g.fill();
  }
}

const needles = new Needles(canvas);
let shown = false;
let pageVisible = document.visibilityState !== "hidden";
let visible = false;
let qrOpen = false;
let raf = 0;
let lastTime = 0;
let busyUntil = 0;

function animatingNow() {
  if (!visible || qrOpen) return false;
  if (reduce) return performance.now() < busyUntil;
  if (needles.mode !== "waiting") return true;
  return performance.now() < busyUntil;
}

function frame(now) {
  raf = 0;
  if (!visible || qrOpen) return;
  const dt = lastTime ? Math.min(0.034, Math.max(0, (now - lastTime) / 1000)) : 0.016;
  lastTime = now;
  needles.draw(dt);
  if (animatingNow()) raf = requestAnimationFrame(frame);
}

function start() {
  if (raf || !visible || qrOpen) return;
  lastTime = 0;
  raf = requestAnimationFrame(frame);
}

function stop() {
  if (raf) cancelAnimationFrame(raf);
  raf = 0;
}

function kick(ms = 450) {
  busyUntil = Math.max(busyUntil, performance.now() + ms);
  start();
}

function fitHeadline() {
  if (!titleEl._shown) return;
  titleEl.style.removeProperty("font-size");
  const size = parseFloat(getComputedStyle(titleEl).fontSize) || 64;
  const available = titleEl.clientWidth;
  const needed = titleEl.scrollWidth;
  if (available > 0 && needed > available) {
    titleEl.style.fontSize = Math.max(15, (size * available) / needed) + "px";
  }
}

function layout() {
  const w = window.innerWidth;
  const h = window.innerHeight;
  if (!w || !h) return;
  needles.size(w, h, Math.min(window.devicePixelRatio || 1, 3));
  fitHeadline();
}

function setText(el, text) {
  if ((el._shown ?? el.textContent) === text) return;
  const previous = el._shown ?? el.textContent;
  el._shown = text;
  if (!reduce) {
    el.textContent = text;
    return;
  }
  const old = document.createElement("span");
  old.className = "ghost";
  old.setAttribute("aria-hidden", "true");
  old.textContent = previous;
  const current = document.createElement("span");
  current.textContent = text;
  el.textContent = "";
  el.append(old, current);
  const finish = () => {
    if (current.isConnected) {
      el.textContent = "";
      el.append(current);
    }
    old.remove();
  };
  try {
    old.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 300, easing: "ease" })
      .finished.then(finish)
      .catch(finish);
    current.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 300, easing: "ease" });
    setTimeout(() => {
      finish();
      fitHeadline();
    }, 320);
  } catch {
    finish();
  }
}

function modeFor(state) {
  if (state.status === "broadcasting") return "on";
  if (state.status === "paused") return "off";
  return "waiting";
}

let mode = "waiting";
let ready = false;

function render(state) {
  const first = !ready;
  const nextMode = modeFor(state);
  const changed = first || nextMode !== mode;

  setText(titleEl, state.title || "");
  setText(detailEl, state.detail || "");
  enabledEl.setAttribute("aria-checked", String(!!state.enabled));
  loginEl.setAttribute("aria-checked", String(!!state.openAtLogin));

  if (changed) {
    needles.setMode(nextMode, first);
    mode = nextMode;
  }
  ready = true;
  fitHeadline();

  const wave = reduce ? 450 : Math.max(900, (needles.maxR / 620) * 1000 + 900);
  kick(first ? 450 : changed ? wave : 350);
  if (first && reduce) setTimeout(fitHeadline, 340);
}

function setQr(open) {
  qrOpen = open;
  document.body.classList.toggle("showing-qr", open);
  qrBox.hidden = !open;
  phoneEl.setAttribute("aria-pressed", String(open));
  if (open) stop();
  else {
    layout();
    kick(500);
  }
}

function setVisible(next) {
  if (next === visible) return;
  visible = next;
  if (!visible) stop();
  else {
    layout();
    fitHeadline();
    kick(500);
  }
}

function updateVisible() {
  setVisible(shown && pageVisible);
}

enabledEl.addEventListener("click", () => {
  const on = enabledEl.getAttribute("aria-checked") !== "true";
  invoke("set_enabled", { on });
});
loginEl.addEventListener("click", () => {
  const on = loginEl.getAttribute("aria-checked") !== "true";
  invoke("set_open_at_login", { on });
});
phoneEl.addEventListener("click", () => setQr(!qrOpen));
$("quit").addEventListener("click", () => invoke("quit"));

window.addEventListener("pointerdown", (e) => {
  if (e.button !== 0 || reduce || needles.mode === "waiting") return;
  const T = needles.touch;
  T.down = true;
  T.px = e.clientX;
  T.py = e.clientY;
  start();
});
window.addEventListener("pointermove", (e) => {
  const T = needles.touch;
  if (!T.down) return;
  T.px = e.clientX;
  T.py = e.clientY;
});
const pointerUp = () => {
  const T = needles.touch;
  if (!T.down) return;
  T.down = false;
  start();
};
window.addEventListener("pointerup", pointerUp);
window.addEventListener("pointercancel", pointerUp);
window.addEventListener("blur", pointerUp);

window.addEventListener("resize", () => {
  layout();
  kick(500);
});
ui.addEventListener("scroll", () => kick(350), { passive: true });
document.addEventListener("visibilitychange", () => {
  pageVisible = document.visibilityState !== "hidden";
  updateVisible();
});
calm.addEventListener?.("change", (e) => {
  reduce = e.matches;
  needles.snapAngles = true;
  needles.snapMask = true;
  if (!reduce && needles.mode !== "waiting") start();
  kick(450);
});
dark.addEventListener?.("change", () => {
  needles.colors = readColors();
  kick(350);
});
document.fonts?.ready.then(() => {
  fitHeadline();
  kick(450);
});

layout();
Promise.all([
  listen("state", (event) => render(event.payload)),
  listen("window-visible", (event) => {
    shown = !!event.payload;
    updateVisible();
  }),
]).then(async () => {
  shown = await invoke("window_visible");
  updateVisible();
  render(await invoke("get_state"));
});
