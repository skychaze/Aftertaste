// Vector controls, displacement maps and layout helpers from AfterTaste Midnight.
const $ = (s) => document.querySelector(s),
  tabs = ["Today", "History", "Insights", "Genres"],
  icons = {
    Today: "M3 14v-2a9 9 0 0 1 18 0v6q0 2-2 2h-3v-8h5M3 12h5v8H5q-2 0-2-2z",
    History: "M3 5v6h6M3 11a9 9 0 1 1 2 7M12 7v5l3 2",
    Insights: "M4 18v-7m5 7V4m6 14V8m5 10v-5",
    Genres:
      "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0",
    info: "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M12 11v5m0-9v.3",
    update: "M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4",
    moon: "M20 15A9 9 0 0 1 9 3a9 9 0 1 0 11 12Z",
    close: "M6 6l12 12m0-12L6 18",
    next: "M6 5l10 7-10 7zM19 5v14",
    back: "M18 5 8 12l10 7zM5 5v14",
    pause: "M9 5v14M15 5v14",
    play: "M6 4l13 8-13 8Z",
    heart: "M12 21 3.5 12C-1 5 7 1 12 7 17 1 25 5 20.5 12Z",
    open: "M14 4h6v6M20 4 10 14M10 5H4v15h15v-6",
    search: "M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0M16 16l5 5",
    down: "M5 9l7 7 7-7",
    arrow: "M9 5l7 7-7 7",
    left: "M15 5l-7 7 7 7",
    check: "M4 12l6 6 10-12",
  };
const ico = (k, w = 21, fill = false) =>
  '<svg viewBox="0 0 24 24" width="' +
  w +
  '" height="' +
  w +
  '" stroke="currentColor" stroke-width="' +
  (k == "pause" ? 3 : 1.9) +
  '" fill="' +
  (fill ? "currentColor" : "none") +
  '" stroke-linejoin="round" stroke-linecap="round"><path d="' +
  icons[k] +
  '"/></svg>';
const mark =
  '<svg width="26" height="26" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">    <path fill="currentColor" fill-rule="evenodd" d="M54,28a26,26 0,1 0,0 52a26,26 0,1 0,0 -52M54,34a20,20 0,1 1,0 40a20,20 0,1 1,0 -40M54,41a13,13 0,1 0,0 26a13,13 0,1 0,0 -26M54,47a7,7 0,1 1,0 14a7,7 0,1 1,0 -14" />  <path fill="currentColor" d="M53,51h2v6h-2zM74,25h6v23l-14,14l-4,-4l12,-12z" /></svg>';
const repeat = (n, fn) => Array.from({ length: n }, (_, i) => fn(i)).join("");
const btn = (txt, action, cls = "", label = "") =>
    '<button class="' +
    cls +
    '" data-go="' +
    action +
    '" ' +
    (label ? 'aria-label="' + label + '"' : "") +
    ">" +
    txt +
    "</button>",
  line = (a, b, c = "") => '<div class="line ' + c + '">' + a + b + "</div>",
  sub = (x) => "<small>" + x + "</small>",
  bar = (n) => '<div class="track"><i style="width:' + n + '%"></i></div>',
  head = (x, y = "") => line("<h3>" + x + "</h3>", y, "space"),
  link = (x, g) => btn(x, g, "link"),
  cta = (x, g) => btn(x, g, "cta"),
  rail = (list, v, act) =>
    '<div class="rail">' +
    list.map((x, i) => btn(x, act + i, i == v ? "active" : "")).join("") +
    "</div>",
  big = (x) => '<div class="big">' + x + "</div>",
  pair = (a, b, c, d) =>
    '<div class="pair block"><div><b>' +
    a +
    "</b>" +
    sub(b) +
    "</div><div><b>" +
    c +
    "</b>" +
    sub(d) +
    "</div></div>",
  title = (x, y = "") => line("<h1>" + x + "</h1>", y);
const choices = (list, v, act) =>
  '<button class="tag" aria-haspopup="menu" aria-expanded="false" data-list="' +
  escapeText(JSON.stringify(list)) +
  '" data-key="' +
  act +
  '" data-value="' +
  v +
  '">' +
  list[v] +
  '<svg width="12" height="8" viewBox="0 0 12 8"><path d="m1 1 5 5 5-5" stroke="currentColor" stroke-width="1.8" fill="none"/></svg></button>';
const maps = new Map();
let uid = 0,
  amount = 43;
function lensMap(w, h) {
  let key = w + "-" + h;
  if (maps.has(key)) return maps.get(key);
  let c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  let ctx = c.getContext("2d"),
    d = ctx.createImageData(w, h);
  for (let y = 0; y < h; y++)
    for (let x = 0; x < w; x++) {
      let dx = x + 0.5 - Math.min(w - h / 2, Math.max(h / 2, x + 0.5)),
        dy = y + 0.5 - h / 2,
        r = Math.hypot(dx, dy) || 0.001,
        depth = h / 2 - 12 - r;
      let t = Math.min(1, Math.max(0, depth / 16)),
        bend = 0.82 * Math.pow(1 - t, 2.1) + 0.09 * (r / 34);
      let offset = 4 * (x + y * w);
      d.data[offset] = 128 - ((127 * dx) / r) * bend;
      d.data[offset + 1] = 128 - ((127 * dy) / r) * bend;
      d.data[offset + 2] = 128;
      d.data[offset + 3] = 255;
    }
  ctx.putImageData(d, 0, 0);
  let result = c.toDataURL();
  maps.set(key, result);
  return result;
}
function opticalCopy(source) {
  const copy = source.cloneNode(true);
  if (!("inert" in HTMLElement.prototype)) {
    for (const control of copy.querySelectorAll("button,input,select,textarea,[tabindex],a")) {
      control.tabIndex = -1;
      if ("disabled" in control) control.disabled = true;
    }
  }
  return copy;
}
function lens(s) {
  const el = s.el,
    sc = el.querySelector(".scroll"),
    nav = el.querySelector("nav"),
    top = el.querySelector("header");
  el.append(top);
  s.observer?.disconnect();
  let bubble = document.createElement("div");
  bubble.className = "bubble";
  nav.prepend(bubble);
  let pos = s.tab,
    down = null,
    drag = false;
  function glass(host, strength, soft) {
    let layer = document.createElement("div");
    layer.className = "optic";
    layer.inert = true;
    layer.setAttribute("aria-hidden", "true");
    layer.ariaHidden = "true";
    host.prepend(layer);
    let sample = document.createElement("div");
    sample.className = "sample";
    layer.append(sample);
    function build() {
      let w = host.clientWidth + 24,
        h = host.clientHeight + 24,
        id = "glass" + ++uid;
      sample.style.cssText =
        "width:" +
        w +
        "px;height:" +
        h +
        "px;top:-12px;left:-12px;filter:url(#" +
        id +
        ")";
      sample.innerHTML =
        '<svg width="0" height="0" style="position:absolute"><filter id="' +
        id +
        '" x="0" y="0" width="100%" height="100%" color-interpolation-filters="sRGB"><feImage href="' +
        lensMap(w, h) +
        '" preserveAspectRatio="none" result="warp"/><feDisplacementMap in="SourceGraphic" in2="warp" xChannelSelector="R" yChannelSelector="G" scale="' +
        amount * strength +
        '"/><feGaussianBlur stdDeviation="' +
        soft +
        '"/><feColorMatrix type="saturate" values="1.55"/></filter></svg>';
      let copy = opticalCopy(sc);
      copy.style.width = sc.clientWidth + "px";
      sample.append(copy);
      sync();
    }
    function sync() {
      let copy = sample.lastElementChild;
      if (!copy) return;
      let r = host.getBoundingClientRect(),
        p = sc.getBoundingClientRect();
      copy.style.transform =
        "translate3d(" +
        (12 + p.left - r.left) +
        "px," +
        (12 + p.top - r.top - sc.scrollTop) +
        "px,0)";
    }
    return { build, sync };
  }
  let layers = [
    glass(top, 1, 0.95),
    glass(nav, 1.1, 1.4),
    glass(bubble, 1.28, 0.8),
  ];
  let player = el.querySelector(".mini");
  if (player) layers.push(glass(player, 1.1, 1.65));
  function sync() {
    layers.forEach((x) => x.sync());
  }
  function rebuild() {
    layers.forEach((x) => x.build());
  }
  function move(n) {
    pos = n;
    nav
      .querySelectorAll(":scope>button")
      .forEach((b, j) => b.classList.toggle("hovered", j == Math.round(n)));
    bubble.style.transform = "translateX(" + n * 100 + "%)";
    layers[2].sync();
  }
  move(pos);
  rebuild();
  s.resample = rebuild;
  sc.addEventListener("scroll", sync, { passive: true });

  let width = el.clientWidth;
  s.observer = new ResizeObserver(() => {
    if (width !== el.clientWidth) {
      width = el.clientWidth;
      rebuild();
    }
  });
  s.observer.observe(el);
  for (let host of [nav, top])
    host.onwheel = (e) => {
      e.preventDefault();
      sc.scrollTop += e.deltaY;
    };
  nav.onpointerdown = (e) => {
    down = e.clientX;
    drag = false;
    nav.classList.add("drag");
    layers[2].sync();
  };
  nav.onpointermove = (e) => {
    let x = e.clientX - nav.getBoundingClientRect().left;
    nav.style.setProperty("--mx", x + "px");
    if (down == null || (!drag && Math.abs(e.clientX - down) < 4)) return;
    drag = true;
    nav.setPointerCapture(e.pointerId);
    move(
      Math.max(0, Math.min(3, ((x - 5) / (nav.clientWidth - 10)) * 4 - 0.5)),
    );
  };
  function release() {
    down = null;
    nav.classList.remove("drag");
    move(s.tab);
  }
  nav.onpointerup = () => {
    let n = Math.round(pos);
    if (!drag) return release();
    down = null;
    nav.classList.remove("drag");
    move(n);
    act(s, "tab" + n);
  };
  nav.onclick = (e) => {
    if (drag) e.stopPropagation();
  };
  nav.onpointercancel = release;
  nav.onpointerleave = () => {
    if (!drag) release();
  };
}
const bars = (nums, labels, v, action) =>
  '<div class="bars">' +
  nums
    .map((x, i) =>
      btn(
        '<i style="height:' +
          Math.max(3, (x / Math.max(1, ...nums)) * 77) +
          '%"></i>' +
          labels[i],
        action + i,
        v == i ? "active" : "",
      ),
    )
    .join("") +
  "</div>";
const months = "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split(" "),
  week = ["M", "T", "W", "T", "F", "S", "S"];
const periods = ["1 month", "3 months", "6 months", "This year", "All time"];
function surface() {
  let defs = document.createElement("div");
  defs.style = "position:absolute;width:0;height:0;overflow:hidden";
  defs.innerHTML =
    '<svg width="0" height="0"><filter id="curve" x="0" y="0" width="100%" height="100%" color-interpolation-filters="sRGB"><feImage href="' +
    lensMap(112, 64) +
    '" preserveAspectRatio="none" result="map"/><feDisplacementMap in="SourceGraphic" in2="map" xChannelSelector="R" yChannelSelector="G" scale="13"/><feGaussianBlur stdDeviation="2.25"/></filter></svg>';
  document.body.append(defs);
}
const escapeText = (v) =>
  v
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;").replaceAll("'","&#39;");
const fmt = (t) =>
    Math.floor(t / 60) + ":" + String(Math.floor(t) % 60).padStart(2, "0"),
  hm = (n) => Math.floor(n / 60) + "h " + (n % 60) + "m";
function plateMap(w, h, r) {
  const key = "r" + w + "x" + h + "x" + r;
  if (maps.has(key)) return maps.get(key);
  const canvas = document.createElement("canvas");
  canvas.width = w;
  canvas.height = h;
  let ctx = canvas.getContext("2d"),
    map = ctx.createImageData(w, h);
  for (let y = 0; y < h; y++)
    for (let x = 0; x < w; x++) {
      let a = Math.abs(x - w / 2) - (w / 2 - r - 16),
        b = Math.abs(y - h / 2) - (h / 2 - r - 16),
        u = Math.max(0, a),
        v = Math.max(0, b),
        d = Math.hypot(u, v),
        inside = r - d - Math.min(Math.max(a, b), 0),
        t = Math.max(0, 1 - Math.max(inside, 0) / 23),
        f = 118 * t * t * (1.7 - 2.55 * t);
      let nx = d ? u / d : a > b ? 1 : 0,
        ny = d ? v / d : b >= a ? 1 : 0,
        j = (y * w + x) * 4;
      map.data[j] = 128 - Math.sign(x - w / 2) * nx * f + 12 * Math.sin(y / 47);
      map.data[j + 1] =
        128 - Math.sign(y - h / 2) * ny * f + 12 * Math.sin(x / 65);
      map.data[j + 3] = 255;
    }
  ctx.putImageData(map, 0, 0);
  let url = canvas.toDataURL();
  if (maps.size > 70) maps.clear();
  maps.set(key, url);
  return url;
}
function refract(host) {
  if (!host) return;
  host.querySelector(":scope>.prism")?.remove();
  let menu = host.classList.contains("menu"),
    src = menu && $(".sheet") ? $(".sheet .paper") : sc(),
    p = src.getBoundingClientRect(),
    q = host.getBoundingClientRect(),
    w = host.clientWidth + 32,
    h = host.clientHeight + 32,
    id = "pr" + ++uid;
  let prism = document.createElement("div");
  prism.className = "prism";
  prism.inert = true;
  prism.setAttribute("aria-hidden", "true");
  prism.ariaHidden = "true";
  prism.innerHTML =
    '<div class="sample" style="top:-16px;left:-16px;width:' +
    w +
    "px;height:" +
    h +
    "px;filter:url(#" +
    id +
    ')"><svg width="0" height="0" style="position:absolute"><filter id="' +
    id +
    '" x="0" y="0" width="100%" height="100%" color-interpolation-filters="sRGB"><feImage href="' +
    plateMap(w, h, menu ? 23 : 30) +
    '" preserveAspectRatio="none" result="opticMap"/><feDisplacementMap in="SourceGraphic" in2="opticMap" scale="63" xChannelSelector="R" yChannelSelector="G"/><feGaussianBlur stdDeviation="' +
    (menu ? 4.1 : 4.6) +
    '"/><feColorMatrix type="saturate" values="1.65"/></filter></svg></div>';
  let copy = opticalCopy(src);
  copy.style.cssText =
    "position:absolute;top:0;left:0;width:" +
    src.clientWidth +
    "px;height:auto;max-height:none;overflow:visible;transform:translate(" +
    (16 + p.left - q.left) +
    "px," +
    (16 + p.top - q.top - src.scrollTop) +
    "px)";
  prism.firstChild.append(copy);
  let rim = document.createElement("div");
  rim.className = "glint";
  let sharp = prism.firstChild.cloneNode(true),
    filter = sharp.querySelector("filter");
  filter.id = id + "rim";
  sharp.style.filter = "url(#" + filter.id + ")";
  filter.querySelector("feGaussianBlur").setAttribute("stdDeviation", "0.8");
  filter.querySelector("feColorMatrix").setAttribute("values", "1.9");
  rim.append(sharp);
  prism.append(rim);
  host.append(prism);
  // Keep the sampled background in screen coordinates while dragging a sheet.
  return (dy) => {
    const transform = "translate(" + (16 + p.left - q.left) + "px," +
      (16 + p.top - q.top - src.scrollTop - dy) + "px)";
    copy.style.transform = transform;
    sharp.lastElementChild.style.transform = transform;
  };
}
function dismiss() {
  s.el.querySelector(":scope > .menu")?.remove();
  s.el.querySelector(":scope > .menuBackdrop")?.remove();
  s.el.classList.remove("menuOpen");
  if (menuOwner) menuOwner.ariaExpanded = "false";
  menuOwner = null;
}
function popup(b, list = b.dataset.list, key = b.dataset.key) {
  if (menuOwner === b) {
    dismiss();
    return;
  }
  dismiss();
  menuOwner = b;
  b.ariaExpanded = "true";
  let m = document.createElement("section");
  m.className = "menu";
  if (key === "player" || key === "launch") m.classList.add("musicMenu");
  m.role = "menu";
  let items = JSON.parse(list);
  m.innerHTML =
    '<div class="paper">' +
    items
      .map(
        (t, i) =>
          '<button role="menuitem" class="' +
          (i == b.dataset.value ? "picked" : "") +
          '" data-go="' +
          key +
          i +
          '">' +
          t +
          (i == b.dataset.value ? ico("check", 16) : "") +
          "</button>",
      )
      .join("") +
    "</div>";
  // Stop any ongoing fling before sampling the glass. Only the menu can scroll.
  const backdrop = document.createElement("div");
  backdrop.className = "menuBackdrop";
  backdrop.setAttribute("aria-hidden", "true");
  s.el.classList.add("menuOpen");
  s.el.append(backdrop, m);
  let r = b.getBoundingClientRect(),
    p = s.el.getBoundingClientRect();
  m.style.right =
    Math.max(10, Math.min(p.width - m.offsetWidth - 10, p.right - r.right)) +
    "px";
  m.style.top =
    Math.max(
      10,
      r.bottom - p.top + 6 + m.offsetHeight < p.height - 8
        ? r.bottom - p.top + 6
        : r.top - p.top - m.offsetHeight - 6,
    ) + "px";
  refract(m);
  let selected = m.firstChild.querySelector(".picked") || m.querySelector(".musicMenu button");
  if (selected) {
    m.firstChild.scrollTop = Math.max(0, selected.offsetTop - 95);
    selected.focus({ preventScroll: true });
  }
  m.onkeydown = (e) => {
    if (["ArrowUp", "ArrowDown"].includes(e.key)) {
      e.preventDefault();
      let buttons = [...m.firstChild.children];
      buttons[
        (buttons.indexOf(document.activeElement) +
          (e.key == "ArrowUp" ? -1 : 1) +
          buttons.length) %
          buttons.length
      ].focus();
    }
  };
}
const sc = () => s.el.querySelector(":scope>.scroll");
function attachGlass(input) {
  let area = document.createElement("div");
  area.className = "seekArea";
  input.before(area);
  area.innerHTML = '<div class="seekLine"><span class="seekKnob"></span></div>';
  area.append(input);
  area.style.setProperty("--progress", ((s.draft - 15) / 345) * 100 + "%");
}
function seek() {
  let input = sc().querySelector(".seek");
  if (!input) return;
  let area = input.parentElement,
    t = fmt(s.pos);
  area.style.setProperty(
    "--progress",
    Math.max(0, Math.min(100, (100 * s.pos) / duration[s.i])) + "%",
  );
  if (input.value != Math.floor(s.pos)) input.value = Math.floor(s.pos);
  if (area.nextElementSibling.firstChild.textContent !== t)
    area.nextElementSibling.firstChild.textContent = t;
  if (input.ariaValueText !== t) input.ariaValueText = t;
}
function renderOverlay(refreshing = false) {
  const el = s.el;
  const current = el.querySelector(":scope>.story,:scope>.shade");
  if (!current) holdFocus = document.activeElement;
  current?.remove();
  if (!s.detail) {
    for (let child of el.children) child.inert = false;
    if (s.pending || s.dirty) draw();
    else {
      seek();
      if (holdFocus?.isConnected) holdFocus.focus({ preventScroll: true });
    }
    return;
  }
  if (s.detail) {
    el.insertAdjacentHTML("beforeend", s.detail == "story" ? story() : sheet());
    for (let child of el.children)
      child.inert = !child.matches(".story,.shade");
    if (s.detail != "story") {
      let sh = $(".sheet");
      if (refreshing) sh.style.animation = "none";
      const syncGlass = refract(sh);
      function dragSheet(dy) {
        sh.style.transform = dy ? "translateY(" + dy + "px)" : "";
        syncGlass(dy);
      }
      let goal = sh.querySelector(":scope > .paper input[type=range]");
      if (goal) attachGlass(goal);
      let handle = sh.querySelector(".handle"),
        start;
      handle.onpointerdown = (e) => {
        start = e.clientY;
        handle.setPointerCapture(e.pointerId);
      };
      handle.onpointermove = (e) => {
        if (handle.hasPointerCapture(e.pointerId))
          dragSheet(Math.max(0, e.clientY - start));
      };
      handle.onpointercancel = () => dragSheet(0);
      handle.onpointerup = (e) => {
        dragSheet(0);
        if (e.clientY - start > 38) act(s, "close");
      };

    }
  }
}
window.addEventListener("resize", () => {
  if (menuOwner) goBack();
});
function filters() {
  const el = document.createElement("div");
  el.style.cssText = "position:absolute;width:0;height:0;overflow:hidden";
  el.innerHTML =
    '<svg width="0" height="0">' +
    [
      ["droplet", 32, 23, 15],
      ["lensDisc", 250, 250, 62],
    ]
      .map(([id, w, h, strength]) => {
        let c = document.createElement("canvas");
        c.width = w;
        c.height = h;
        let ctx = c.getContext("2d"),
          p = ctx.createImageData(w, h);
        for (let y = 0; y < h; y++)
          for (let x = 0; x < w; x++) {
            let u = (2 * (x + 0.5)) / w - 1,
              v = (2 * (y + 0.5)) / h - 1,
              r = Math.min(1, Math.hypot(u, v)),
              k = 97 * (1 - 2.2 * r ** 6),
              j = 4 * (y * w + x);
            p.data[j] = 128 - u * k;
            p.data[j + 1] = 128 - v * k;
            p.data[j + 3] = 255;
          }
        ctx.putImageData(p, 0, 0);
        return (
          '<filter id="' +
          id +
          '" x="0" y="0" width="100%" height="100%" color-interpolation-filters="sRGB"><feImage href="' +
          c.toDataURL() +
          '" preserveAspectRatio="none" result="drop"/><feDisplacementMap in="SourceGraphic" in2="drop" scale="' +
          strength +
          '" xChannelSelector="R" yChannelSelector="G"/></filter>'
        );
      })
      .join("") +
    "</svg>";
  document.body.append(el);
}
icons.sun =
  "M17 12a5 5 0 1 1-10 0 5 5 0 0 1 10 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.4 1.4m11.2 11.2L19 19M5 19l1.4-1.4M17.6 6.4 19 5";
