// The Android tracker is the only source of playback, library and analytics state.
const send = (name, value = "") => Android.send(name, String(value));
const s = {
  el: $("#app"),
  tab: 0,
  i: 0,
  pos: 0,
  section: 0,
  slot: null,
  slide: 0,
  week: 0,
  month: new Date().getMonth(),
  days: false,
  page: 0,
  offset: [0, 0, 0, 0],
  detail: "",
  stack: [],
};
let model,
  backgrounds = [],
  items = [],
  feed = [],
  tracks = [],
  artists = [],
  albums = [],
  duration = [],
  chosen = [],
  plays = [],
  minutes = [],
  known = [],
  pct = [],
  leaders = [],
  parts = [],
  partNames = [],
  peak = 0,
  live = false,
  holdFocus,
  menuOwner,
  seconds = 0,
  scrubbing = false;
// Android WebView can measure percentage heights against a zero-height wrap-content root.
function fitWindow() {
  document.documentElement.style.height = window.innerHeight + "px";
  document.documentElement.style.setProperty(
    "--window-height",
    innerHeight + "px",
  );
}
window.addEventListener("resize", fitWindow);
fitWindow();
const skin = document.createElement("style");
document.head.append(skin);
const art = (i) => '<span class="cover pic' + i + '"></span>';
const textOnly = (x) => {
  let el = document.createElement("textarea");

  el.innerHTML = x;
  return el.value;
};
function catalog(list) {
  backgrounds = list;
  list.forEach((x, i) =>
    document.documentElement.style.setProperty(
      "--scene" + i,
      "url(/scene/" + x.id + ")",
    ),
  );
  if (model) receive(model);
}
let seekUntil = 0,
  searchTimer,
  deferred,
  elapsed = 0,
  uiReadySent = false;
const listening = (time) =>
  time >= 3600 ? hm(Math.floor(time / 60)) : fmt(time);
const nameFor = (name) =>
  name.toLowerCase() === "other" ? "Unclassified" : escapeText(name);
const primaryGenre = () =>
  Math.max(
    0,
    known.findIndex((name) => name !== "Unclassified"),
  );
function coverReady(key) {
  if (!items.some((item) => item.id === key)) return;
  document.documentElement.style.setProperty(
    "--cover-" + key,
    "url(/cover/" + key + "?ready=" + Date.now() + ")",
  );
}
function clock(ms, total, active) {
  elapsed = active;
  const progress = sc()?.querySelector(".stats .track i");
  if (progress)
    progress.style.width = Math.min(100, (total * 100) / (60 * s.goal)) + "%";
  const count = $(".sheet > .paper .elapsed");
  if (count) count.textContent = listening(active);
  if (s.detail === "goal" && $(".sheet > .paper small"))
    $(".sheet > .paper small").textContent =
      "Today you’ve listened for " + Math.floor(total / 60) + " minutes.";

  seconds = total;
  if (!scrubbing && performance.now() > seekUntil) {
    s.pos = Math.floor(ms / 1000);
    if (sc()) seek();
  }
  let label = sc()?.querySelector(".stats h2");
  if (label) label.textContent = hm(Math.floor(seconds / 60));
}
function receive(data) {
  const changed = s.tab !== data.tab;
  if (
    !changed &&
    (scrubbing || menuOwner || ["edit", "goal", "story", "palette", "updates"].includes(s.detail))
  ) {
    deferred = data;
    return;
  }
  deferred = null;
  // A scan tick should leave the list, scroll momentum and glass layers intact.
  const status = s.detail === "genre" && $(".sheet > .paper .genre-scan");
  if (!changed && status && model && !s.dirty && !s.pending &&
      JSON.stringify({ ...model, scanning: data.scanning, processed: data.processed,
        scanTotal: data.scanTotal }) === JSON.stringify(data)) {
    model = data;
    status.innerHTML = scanStatus();
    return;
  }
  const appended = model?.more && data.query === model.query && data.rows?.length > model.rows?.length && data.rows[0]?.id === model.rows[0]?.id;
  const focused = document.activeElement?.type === "search";
  const query = focused ? document.activeElement.value : data.query;
  const fading =
    model &&
    !changed &&
    !s.tab &&
    (data.photo !== model.photo || data.scene !== model.scene);
  const previous = fading && sc()?.querySelector(".vista");
  const oldStyle = previous && getComputedStyle(previous);
  const fade = oldStyle && [
    oldStyle.backgroundImage,
    oldStyle.backgroundPosition,
    oldStyle.backgroundSize,
  ];
  model = data;
  if (!backgrounds.length) return;
  const m = model;
  if (changed) {
    s.stack = [];
    s.detail = "";
    s.tab = m.tab;
  }
  const current = m.current || {
    id: "",
    title: m.access ? "No music playing" : "Enable tracking",
    artist: m.access ? "Choose a music app" : "Allow notification access",
    album: "",
    genre: "",
    seconds: 0,
    plays: 0,
  };
  live = !!m.current;
  Object.assign(s, {
    raw: !m.photo,
    light: m.light,
    paused: m.paused,
    goal: m.goal,
    range: m.range,
    sort: m.sort,
    q: query || "",
    scope: m.scope,
    year: m.years?.indexOf(m.year),
  });
  items = [current];
  const add = (x) => {
    items.push(x);
    return items.length - 1;
  };
  feed = (m.rows || []).map((x) =>
    x.id === current.id && s.tab === 0 ? 0 : add(x),
  );
  s.liked = (m.liked || []).map(add);
  s.journal = (m.journal || []).map(add);
  s.songs = (m.songs || []).map(add);
  const col = (k) => items.map((x) => escapeText(x[k] || ""));
  tracks = col("title");
  artists = col("artist");
  albums = col("album");
  s.labels = col("genre");
  s.likes = items.map((x) => x.liked);
  plays = items.map((x) => x.plays);
  minutes = items.map((x) => Math.floor(x.seconds / 60));
  duration = [Math.max(1, Math.floor(m.duration / 1000))];
  chosen = items.map((x, i) =>
    i
      ? parseInt(x.id.slice(0, 5), 16) % backgrounds.length
      : Math.max(
          0,
          backgrounds.findIndex((b) => b.id === m.scene),
        ),
  );
  skin.textContent =
    items
      .map((x, i) => {
        const scene = backgrounds[chosen[i]],
          url = x.id
            ? "var(--cover-" +
              x.id +
              ",url(/cover/" +
              x.id +
              "?v=" +
              x.revision +
              "))"
            : "var(--pic)";
        return (
          ".pic" +
          i +
          "{--pic:var(--scene" +
          chosen[i] +
          ");--photo:var(--pic);--focus:50%;--thumb:" +
          url +
          ";--playTint:" + scene.accent + "b3;--tint:" +
          scene.accent +
          "}"
        );
      })
      .join("") +
    [
      "star_pass",
      "neon_rain",
      "aurora",
      "mustard_train",
      "moon_tide",
      "golden_field",
    ]
      .map(
        (id, i) =>
          ".picwrap" + i + "{--pic:url(/scene/" + id + ");--photo:var(--pic)}",
      )
      .join("");
  known = (m.slices || []).map((x) => nameFor(x[0]));
  pct = (m.slices || []).map((x) => Math.round(x[1] * 10) / 10);
  leaders = known.map((_, i) => i);
  parts = (m.parts || []).map((x) => Math.round(x[1]));
  partNames = (m.parts || []).map((x) => escapeText(x[0]));
  peak = Math.max(0, parts.indexOf(Math.max(...parts)));
  if (s.detail === "story" && (!feed.length || !leaders.length)) s.detail = "";
  if (s.detail === "track" || s.detail === "edit") {
    if(items[s.track]?.id!==s.selectedId)
      s.track = items.findIndex((x,i) => i>0 && x.id===s.selectedId);
    if (s.track < 0) s.detail = "";
  }
  if ((focused || (appended && !s.detail)) && s.tab === 1 && !changed && sc()) {
    sc().querySelector(".results").innerHTML = results();
    s.resample?.();
    attachPagination();
    return;
  }
  const scroll = $(".sheet>.paper")?.scrollTop;
  draw(!changed, !!s.detail);
  if (!uiReadySent) {
    uiReadySent = true;
    send("uiReady", "1");
  }
  if (scroll && $(".sheet>.paper")) $(".sheet>.paper").scrollTop = scroll;
  if (fade) {
    const copy = document.createElement("div");
    copy.className = "sceneCopy";
    [
      copy.style.backgroundImage,
      copy.style.backgroundPosition,
      copy.style.backgroundSize,
    ] = fade;
    copy.style.backgroundRepeat = "no-repeat";
    sc().querySelector(".vista").prepend(copy);
    setTimeout(() => copy.remove(), 480);
  }
}
function stats() {
  return line(
    "<div><h2>" +
      hm(Math.floor(seconds / 60)) +
      "</h2>" +
      sub(feed.length + " tracks today") +
      "</div>",
    btn(
      "Goal " +
        s.goal +
        " min" +
        bar(Math.min(100, (seconds * 100) / (60 * s.goal))),
      "goal",
      "accent",
    ),
    "stats",
  );
}
const heart = (s, i) =>
  btn(
    ico("heart", 18, s.likes[i]),
    "like" + i,
    s.likes[i] ? "accent" : "",
    (s.likes[i] ? "Unlike " : "Like ") + tracks[i],
  );
const spotifyMark = '<svg aria-hidden="true" viewBox="0 0 24 24" width="24" height="24"><circle cx="12" cy="12" r="12" fill="#1ed760"/><path d="M5 8.3Q12 6 19.4 9.5 M6 12Q12 10 18 13.1 M7 15.5Q12 14 16.8 16.6" stroke="#101510" stroke-width="1.9" stroke-linecap="round" fill="none"/></svg>';
const youtubeMark = '<svg aria-hidden="true" viewBox="0 0 24 24" width="24" height="24"><circle cx="12" cy="12" r="12" fill="#f00"/><circle cx="12" cy="12" r="8" fill="none" stroke="white"/><path d="M10 8v8l6-4z" fill="white"/></svg>';
const musicOptions = JSON.stringify([spotifyMark + "Spotify", youtubeMark + "YouTube Music"]);
const musicPicker = () =>
  '<button class="tag musicPicker" aria-label="Open song in Spotify or YouTube Music" aria-haspopup="menu" aria-expanded="false" data-key="player" data-list="' +
  escapeText(musicOptions) + '"><span>' + youtubeMark + spotifyMark +
  '</span>Open in' + ico("down", 14) + '</button>';

const play = (s, c = "") =>
  btn(
    ico(s.paused ? "play" : "pause", 21, true),
    "play",
    c,
    s.paused ? "Play" : "Pause",
  );
const mini = (s) =>
  '<div class="mini">' +
  btn(
    art(s.i) +
      "<span><b>" +
      tracks[s.i] +
      "</b>" +
      sub(artists[s.i]) +
      "</span>",
    "tab0",
  ) +
  play(s) +
  btn(ico("next", 19, true), "next", "", "Next song") +
  "</div>";
function song(s, i, m = listening(items[i].seconds), rank = "") {
  return (
    '<div class="song">' +
    rank +
    btn(
      art(i) + "<span><b>" + tracks[i] + "</b>" + sub(artists[i]) + "</span>",
      "track" + i,
      "entry",
    ) +
    "<time>" +
    m +
    "</time>" +
    heart(s, i) +
    "</div>"
  );
}
function chooser(i) {
  let selected = chosen[i];
  return (
    '<div class="palette">' +
    line("<b>" + tracks[i] + "</b>", link("Use automatic", "restore")) +
    backgrounds
      .map(
        (x, n) =>
          (n % 6 ? "" : '<div class="groupName">' + x.group + "</div>") +
          '<button class="swatch" data-go="paint' +
          n +
          '" aria-pressed="' +
          (selected === n) +
          '" title="' +
          x.title +
          " · " +
          x.tags.join(", ") +
          '" aria-label="' +
          x.title +
          '" style="background-image:var(--scene' +
          n +
          ')">' +
          (selected === n ? "<span>✓</span>" : "") +
          "</button>",
      )
      .join("") +
    "</div>"
  );
}
function hero(i, content) {
  return (
    '<div class="vista v' +
    s.tab +
    " pic" +
    s.i +
    (s.raw && s.tab === 0 ? " reveal" : "") +
    '">' +
    content +
    "</div>"
  );
}
function today() {
  let i = s.i;
  return (
    hero(
      i,
      '<div class="playing">' +
        btn(art(i), "track" + i, "artbutton", "Song details") +
        "<div>" +
        btn(
          '<h1 class="' +
            (tracks[i].length > 10 ? "longtitle" : "") +
            '">' +
            tracks[i] +
            "</h1>",
          "track" + i,
        ) +
        sub(artists[i]) +
        "</div>" +
        (live ? heart(s, i) : "") +
        '</div><div class="seekArea"><div class="seekLine"><span class="seekKnob"></span></div><input aria-label="Playback position" type="range" class="seek" min="0" max="' +
        duration[i] +
        '" value="' +
        Math.floor(s.pos) +
        '"></div>' +
        line(sub(fmt(s.pos)), sub(fmt(model.duration / 1000)), "timecode") +
        '<div class="controls">' +
        btn(ico("back", 20, true), "prev", "", "Previous") +
        play(s, "play") +
        btn(ico("next", 20, true), "next", "", "Next") +
        "</div>",
    ) +
    (s.raw
      ? ""
      : line(
          btn(
            "<i></i>" + backgrounds[chosen[i]].title,
            "palette",
            "pickScene pic" + i,
          ),
          "",
          "sceneActions",
        )) +
    '<section class="songlist">' +
    head(
      "Today",
      btn(
        '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><rect x="3" y="4" width="18" height="16" rx="4"/><circle cx="9" cy="10" r="1.6"/><path d="M4 17l5-4 3 3 4-5 5 6"/></svg>' +
          (s.raw ? "Photo" : "Cover"),
        "raw",
        "photoMode",
        s.raw ? "Show atmospheric photo" : "Show song cover",
      ),
    ) +
    stats() +
    feed
      .map(
        (j) =>
          '<div class="song pic' +
          j +
          (live && s.i === j ? " current" : "") +
          '">' +
          btn(
            art(j) +
              "<span><b>" +
              tracks[j] +
              "</b>" +
              sub(artists[j]) +
              "</span>" +
              (live && s.i === j
                ? '<em class="playingIcon"><i></i><i></i><i></i></em>'
                : "<time>" + fmt(items[j].seconds) + "</time>"),
            "choose" + j,
            "entry",
          ) +
          heart(s, j) +
          "</div>",
      )
      .join("") +
    "</section>"
  );
}
function results() {
  const ids = feed;
  return ids.length
    ? '<div class="captioned">' +
        ids
          .map((i) =>
            btn(
              (s.sort
                ? '<span class="badge">' +
                  (s.sort == 1 ? plays[i] + " plays" : minutes[i] + " min") +
                  "</span>"
                : "") +
                "<span><b>" +
                tracks[i] +
                "</b>" +
                sub(artists[i]) +
                "</span>",
              "track" + i,
              "tile pic" + i,
            ),
          )
          .join("") +
        "</div>"
    : '<div class="center block"><h3>No matching songs</h3>' +
        sub("Try another artist, title or album.") +
        link("Clear search", "reset") +
        "</div>";
}
function historyPage() {
  const days = model.days.slice(s.page, s.page + 7).reverse();
  const total = model.days.reduce((n, d) => n + d[1], 0);
  const dateLabel = (date) =>
    new Date(date + "T12:00:00").toLocaleDateString("en-GB", {
      day: "numeric",
      month: "short",
    });
  const selected = model.days.find((x) => x[0] === model.date);
  const graph =
    s.days && days.length
      ? bars(
          days.map((x) => x[1]),
          days.map((x) => Number(x[0].slice(-2))),
          days.indexOf(selected),
          "day",
        ) +
        line(
          s.page + 7 < model.days.length
            ? link("Earlier", "earlier")
            : "<span></span>",
          sub(
            dateLabel(days[0][0]) + " – " + dateLabel(days[days.length - 1][0]),
          ) + (s.page ? link("Later", "later") : ""),
        )
      : "";
  return (
    hero(
      0,
      title(
        "History",
        choices(["7 days", "30 days", "90 days"], s.range, "range"),
      ) +
        line(
          "<h3>" + hm(Math.floor(total / 60)) + "</h3>",
          link(s.days ? "Hide days" : "Browse days", "days"),
        ) +
        graph,
    ) +
    '<label class="field">' +
    ico("search", 18) +
    '<input type="search" maxlength="200" aria-label="Search songs" placeholder="Song, artist or album"></label>' +
    head(
      selected
        ? link(
            dateLabel(selected[0]) +
              " • " +
              hm(Math.floor(selected[1] / 60)) +
              " ×",
            "clear",
          )
        : "Your listening",
      choices(["Recent", "Most played", "Listening time"], s.sort, "sort"),
    ) +
    (selected ? link("Day journal", "journal") : "") +
    '<div class="results">' +
    results() +
    "</div>"
  );
}
function analytics() {
  const nums = months.map(
      (_, i) => Math.round((model.monthly[i] || 0) / 360) / 10,
    ),
    sum = Math.round(model.total / 360) / 10,
    m = s.month,
    days = model.active;
  const weights = Array(7).fill(0);
  Object.entries(model.dates).forEach(([date, sec]) => {
    const day = new Date(date + "T12:00:00");
    if (day.getMonth() === m) weights[(day.getDay() + 6) % 7] += sec;
  });
  const value = Math.floor(weights[s.week] / 60);
  let chart =
    '<svg viewBox="0 0 300 119" class="chart">' +
    repeat(
      3,
      (i) => '<path d="M5 ' + (18 + i * 33) + 'h290" stroke="var(--t)"/>',
    ) +
    '<polyline points="' +
    nums
      .map(
        (n, i) => 9 + i * 25.5 + "," + (99 - (n * 83) / Math.max(1, ...nums)),
      )
      .join(" ") +
    '" stroke="var(--a)" fill="none" stroke-width="3"/>' +
    nums
      .map(
        (n, i) =>
          '<g role="button" tabindex="0" aria-label="' +
          months[i] +
          " " +
          n +
          ' hours" data-go="month' +
          i +
          '" style="cursor:pointer"><circle cx="' +
          (9 + i * 25.5) +
          '" cy="' +
          (99 - (n * 83) / Math.max(1, ...nums)) +
          '" r="' +
          (i == m ? 6 : 3) +
          '" fill="var(--a)"/><text x="' +
          (5 + i * 25.5) +
          '" y="114" fill="currentColor" font-size="11">' +
          months[i][0] +
          '</text><rect x="' +
          i * 25 +
          '" width="25" height="119" fill="transparent"/></g>',
      )
      .join("") +
    "</svg>";
  return (
    hero(
      [5, 1, 4][s.year],
      title("Insights", choices(model.years, s.year, "year")) +
        big(sum + " hours") +
        sub("Across " + days + " listening days") +
        pair(
          model.avg + " min",
          "Daily average",
          model.streak + " days",
          "Current streak",
        ),
    ) +
    head(
      "Monthly listening",
      sub(model.total ? "Peak in " + escapeText(model.peak) : ""),
    ) +
    chart +
    line(choices(months, m, "month"), "<b>" + nums[m] + " hours</b>", "row") +
    head("By weekday", sub(months[m])) +
    bars(weights, week, s.week, "week") +
    line(
      "<b>" +
        [
          "Monday",
          "Tuesday",
          "Wednesday",
          "Thursday",
          "Friday",
          "Saturday",
          "Sunday",
        ][s.week] +
        "</b>",
      hm(value),
      "row",
    )
  );
}
const color = (i) =>
  [
    "#9adeff",
    "#7ccabd",
    "#edba7c",
    "#b29cfb",
    "#95a3b5",
    "#fa8fbe",
    "#eef5ac",
    "#6fa0df",
    "#c1976f",
    "#aeeceb",
    "#b4d689",
  ][i % 11];
const genreLine = (i) =>
  btn(
    line(
      '<span><i class="dot" style="background:' +
        color(i) +
        '"></i>' +
        known[i] +
        "</span>",
      '<span class="start">' + pct[i] + "% " + ico("arrow", 15) + "</span>",
      "row",
    ),
    "genre" + i,
    "wide rowpick",
  );
function liked() {
  return (
    s.liked.map((i) => song(s, i, "")).join("") ||
    sub("Tap a heart to save a song here.")
  );
}
function taste() {
  let pos = 0,
    segments = leaders
      .map((i) => color(i) + " " + pos + "% " + (pos += pct[i]) + "%")
      .join(",");
  const order = [...feed].sort((a, b) => plays[b] - plays[a]),
    j = order[0];
  const names = model.artists;
  const top = names[0];
  const artistIndex = (name) => feed.find((i) => items[i].artist === name);
  const idx = s.section === 2 && top ? artistIndex(top[0]) : j;
  const feature =
    s.section && idx
      ? btn(
          art(idx) +
            "<div>" +
            sub(s.section === 1 ? "Most played" : "Top artist") +
            "<h2>" +
            (s.section === 1 ? tracks[j] : escapeText(top[0])) +
            "</h2>" +
            sub(s.section === 1 ? artists[j] : hm(Math.floor(top[1] / 60))) +
            "</div>",
          s.section===2?"artist0":"track" + idx,
          "start feature",
        )
      : leaders.length
        ? btn(
            '<div class="donut" style="background:conic-gradient(' +
              segments +
              ')"><span class="core">' +
              pct[primaryGenre()] +
              "%</span></div><div>" +
              sub("Top genre") +
              "<h2>" +
              known[primaryGenre()] +
              "</h2>" +
              sub("View songs →") +
              "</div>",
            "genre" + primaryGenre(),
            "start feature",
          )
        : sub("No listening in this period");
  let body = s.section
    ? head(
        s.section === 1 ? "On repeat" : "Favourite artists",
        link("Liked music", "liked"),
      ) +
      (s.section === 1
        ? order.map((i, n) => song(s, i, plays[i] + " plays", n + 1)).join("")
        : names
            .map(([name, time], n) => {
              const i = artistIndex(name);
              return btn(
                "<span>" +
                  (n + 1) +
                  "</span>" +
                  (i ? art(i) : "") +
                  '<div style="flex:1;text-align:left"><b>' +
                  escapeText(name) +
                  "</b>" +
                  bar((100 * time) / Math.max(1, top[1])) +
                  "</div>" +
                  hm(Math.floor(time / 60)),
                "artist" + n,
                "song artist",
              );
            })
            .join(""))
    : head("Top genres", link("See all " + leaders.length, "all")) +
      leaders.slice(0, 3).map(genreLine).join("");
  const slot = s.slot ?? peak;
  if (!s.section && leaders.length) {
    if (feed.length)
      body += cta(ico("play", 16, true) + " Play Taste Wrapped", "story0");
    if (parts.length)
      body +=
        head("Listening clock", sub("Peak · " + partNames[peak])) +
        bars(parts, ["AM", "Noon", "PM", "Late"], slot, "slot") +
        line(partNames[slot], "<b>" + parts[slot] + "%</b>", "row");
  }
  if (!s.section) body += link("Unclassified • All history", "unclassified");
  return (
    hero(0, title("Your taste", choices(periods, s.scope, "scope")) + feature) +
    rail(["Genres", "Songs", "Artists"], s.section, "section") +
    body +
    head("Liked music", link("View all", "liked")) +
    liked()
  );
}
function measures() {
  const fav = feed.reduce(
    (a, b) => (plays[b] > plays[a] ? b : a),
    feed[0] ?? 0,
  );
  return {
    fav,
    l: primaryGenre(),
    total: Math.floor(model.total / 60),
    genre: known[primaryGenre()],
    artist: escapeText(model.artists[0]?.[0] || items[fav].artist),
    track: tracks[fav],
  };
}
const chapters = [
  "Listening time",
  "Top genre",
  "Genre mix",
  "Listening clock",
  "Most played",
  "Your card",
];
function story() {
  const i = s.slide,
    { l, top, fav, total, genre, artist, track } = measures(),
    img = "wrap" + i;
  const tracklist = leaders
    .map(
      (j, k) =>
        '<div class="mixRow"><div>' +
        known[j] +
        "</div><b>" +
        pct[j] +
        '%</b><div class="inkbar"><i style="width:' +
        pct[j] +
        "%;background:" +
        color(j) +
        '"></i></div></div>',
    )
    .join("");
  const chapterNav =
    '<div class="chapters">' +
    chapters
      .map((t, j) => btn("<i></i>", "story" + j, j <= i ? "completed" : "", t))
      .join("") +
    "</div>";
  const disc =
    '<div class="record pic' +
    img +
    '"><div class="groove"></div><div class="sticker">' +
    mark +
    "</div></div>";
  const heading = (x, y) =>
    '<div class="storyTitle"><h1>' + x + "</h1><p>" + y + "</p></div>";
  const summary =
    '<div class="printCard">' +
    line(mark, periods[s.scope]) +
    "<h2>" +
    hm(total) +
    "</h2>" +
    sub("Listening time") +
    [
      ["Top genre", genre],
      ["Top artist", artist],
      ["Most played", track],
    ]
      .map(
        ([label, v]) =>
          '<div class="printRow">' +
          sub(label) +
          "<strong>" +
          v +
          "</strong></div>",
      )
      .join("") +
    "</div>";
  const contents = [
    disc +
      heading(
        hm(total),
        "Your listening time across " +
          model.count +
          " songs and " +
          leaders.length +
          " genres.",
      ),
    '<div class="gauge" style="--arc:' +
      pct[l] * 3.6 +
      'deg"><div><strong>' +
      pct[l] +
      "%</strong>" +
      sub("of listening time") +
      "</div></div>" +
      heading(genre, "Your most listened-to genre."),
    heading("Your mix", "Where your listening time went.") +
      '<div class="mixCard">' +
      tracklist +
      "</div>",
    '<div class="horizon"><div class="sun"></div><div class="evening">' +
      parts
        .map(
          (n, j) =>
            '<div><i style="height:' +
            Math.min(115, n * 2.4) +
            'px"></i>' +
            partNames[j] +
            "</div>",
        )
        .join("") +
      "</div></div>" +
      (parts.length
        ? heading(partNames[peak], parts[peak] + "% of your listening.")
        : heading("Listening clock", "No session times available.")),
    '<div class="sleeved">' +
      art(fav) +
      '<div class="spins"><b>' +
      plays[fav] +
      "</b> plays</div></div>" +
      heading(track, artists[fav] + " was on repeat."),
    summary,
  ];
  return (
    '<section role="dialog" aria-modal="true" aria-label="Taste Wrapped" class="story slide' +
    i +
    " pic" +
    img +
    '"><div class="wrapTop">' +
    chapterNav +
    line(
      '<div class="start">' + mark + "AfterTaste Wrapped</div>",
      btn(ico("close", 19), "close", "quit", "Close Wrapped"),
    ) +
    '</div><div class="wrapBody">' +
    (i == 5 ? "" : '<div class="period">' + periods[s.scope] + "</div>") +
    contents[i] +
    '</div><div class="wrapFoot">' +
    (i
      ? btn(ico("left", 20), "story" + (i - 1), "previous", "Previous slide")
      : "<span></span>") +
    '<span class="counter">' +
    (i + 1) +
    " / 6</span>" +
    (i < 5
      ? btn("Next " + ico("arrow", 16), "story" + (i + 1), "forward")
      : btn(ico("update", 18) + " Save card", "share", "forward")) +
    "</div></section>"
  );
}
function chapter(n, focus = false) {
  let old = s.el.querySelector(":scope>.story");
  if (!old || n === s.slide || n < 0 || n >= chapters.length) return;
  s.slide = n;
  old.outerHTML = story();
  if (focus)
    s.el.querySelector(".story .forward").focus({ preventScroll: true });
}
function saveCard() {
  const { total, artist, genre, track } = measures(),
    light = s.light,
    span = periods[s.scope];
  let c = document.createElement("canvas"),
    ctx = c.getContext("2d"),
    image = new Image();
  c.width = 1080;
  c.height = 1440;
  image.onerror = () => send("shareError");
  image.onload = () => {
    const textColor = light ? "#102644" : "#ffffff",
      muted = light ? "#315676" : "#bce5ff",
      base = light ? "#eff7fc" : "#0b1a29";
    ctx.fillStyle = base;
    ctx.fillRect(0, 0, 1080, 1440);
    let h = (1080 * image.height) / image.width;
    ctx.drawImage(image, 0, 0, 1080, h);
    let g = ctx.createLinearGradient(0, 0, 0, h);
    g.addColorStop(0, base + "99");
    g.addColorStop(0.38, base + "0a");
    g.addColorStop(0.98, base);
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, 1080, h);
    function pen(t, x, y, size, col = textColor, w = 920) {
      ctx.fillStyle = col;
      ctx.font = "800 " + size + "px Manrope,sans-serif";
      ctx.fillText(t, x, y, w);
    }
    pen("AfterTaste Wrapped", 70, 115, 48);
    pen(span, 790, 110, 32, textColor, 220);
    pen(hm(total), 68, 637, 122);
    pen("Listening time", 75, 695, 34, muted);
    [
      ["Top genre", genre],
      ["Top artist", artist],
      ["Most played", track],
    ].forEach(([name, value], j) => {
      let y = 785 + j * 194;
      ctx.fillStyle = light ? "#ffffffad" : "#ffffff12";
      ctx.beginPath();
      if (ctx.roundRect) ctx.roundRect(60, y, 960, 170, 44);
      else ctx.rect(60, y, 960, 170);
      ctx.fill();
      pen(name, 104, y + 59, 30, muted);
      pen(textOnly(value), 104, y + 125, 51, textColor, 860);
    });
    c.toBlob((blob) => {
      if (!blob) return send("shareError");
      const reader = new FileReader();
      reader.onload = () => send("share", reader.result.split(",")[1]);
      reader.readAsDataURL(blob);
    }, "image/png");
  };
  image.src = getComputedStyle($(".story"))
    .getPropertyValue("--pic")
    .trim()
    .slice(4, -1)
    .replaceAll('"', "");
}
let updateInfo = {status:"Checking for updates…", installed:""};
function setUpdateInfo(info) {
  const previous = updateInfo;
  updateInfo = info;
  if (s.detail === "updates") {
    if (previous.action === info.action && previous.notes === info.notes &&
        previous.installed === info.installed) {
      $(".updateBody [role=status]").textContent = info.status;
      return;
    }
    const notesY = $(".updateBody .notes")?.scrollTop || 0;
    const y = $(".sheet > .paper")?.scrollTop || 0;
    renderOverlay(true);
    $(".sheet > .paper").scrollTop = y;
    if ($(".updateBody .notes")) $(".updateBody .notes").scrollTop = notesY;
  }
}
function scanStatus() {
  if (!model.scanning) return (model.scanTotal && model.scanUpdated != null
    ? sub("Last scan • " + model.scanUpdated + " classified out of " + model.scanTotal + " checked")
    : "") + cta("Check genres again", "scan") +
    sub("Tap a song to set its genre manually.");
  return sub(model.scanTotal
    ? "Checking library • " + model.processed + " of " + model.scanTotal + " checked"
    : "Checking library…");
}
function sheet() {
  let d = s.detail,
    i = s.track,
    h = "",
    body = "",
    close = btn(ico("close"), "close", "", "Close");
  if (d === "updates") {
    h = "App updates";
    body = '<div class="updateBody"><p role="status">' + escapeText(updateInfo.status) +
      '</p>' + sub(escapeText(updateInfo.installed)) +
      (updateInfo.notes ? '<p class="notes">' + escapeText(updateInfo.notes) + '</p>' : '') +
      (updateInfo.action ? cta(escapeText(updateInfo.action), "updateAction") : "") +
      cta("Close","close") + '</div>';
  }
  if (d === "palette") {
    h = "Backgrounds";
    body = chooser(0);
  }
  if (d === "track" || d === "edit") {
    h = d === "edit" ? "Edit genre" : "Song details";
    body =
      '<div class="start block">' +
      art(i) +
      "<div><h2>" +
      tracks[i] +
      "</h2>" +
      sub(artists[i]) +
      sub(albums[i]) +
      "</div>" +
      heart(s, i) +
      "</div>";
    if (d === "edit")
      body +=
        "<p>Choose a saved genre</p>" +
        (model.genres.length
          ? choices(model.genres.map(escapeText), s.pick, "pick")
          : "") +
        '<label class="field"><input aria-label="New genre" maxlength="35" placeholder="Or type a new genre"></label>' +
        cta("Save genre", "save") +
        cta("Cancel", "close");
    else
      body +=
        (plays[i]
          ? pair(
              i === 0
                ? '<span class="elapsed">' + listening(elapsed) + "</span>"
                : listening(items[i].seconds),
              "Listening time",
              plays[i],
              "Plays",
            )
          : "") +
        (items[i].last
          ? '<p class="row">Last played ' +
            new Date(items[i].last).toLocaleString() +
            "</p>"
          : "") +
        line(
          "<b>" + nameFor(items[i].genre || "Other") + "</b>",
          link("Edit genre", "edit"),
          "row",
        ) +
        musicPicker() +
        (i === 0 && model.canRepeat
          ? cta("Repeat " + model.repeat.toLowerCase(), "repeat")
          : "");
  }
  if (d === "info") {
    h = "How tracking works";
    body =
      "<p>AfterTaste reads music notifications and keeps your listening history on this device.</p><p>Tap a song to edit its genre. Use the heart to save it to Liked music.</p>" +
      cta(
        model.access ? "Notification settings" : "Allow notification access",
        "access",
      ) +
      cta("Got it", "close");
  }
  if (d === "goal") {
    h = "Daily goal";
    body =
      big(s.draft + " min") +
      '<input aria-label="Goal in minutes" class="wide" type="range" min="15" max="360" step="15" value="' +
      s.draft +
      '">' +
      sub(
        "Today you’ve listened for " + Math.floor(seconds / 60) + " minutes.",
      ) +
      cta("Save goal", "done");
  }
  if (d === "liked") {
    h = "Liked music";
    body = sub("Saved across all time") + liked();
  }
  if (d === "all") {
    h = "All your genres";
    body =
      sub(periods[s.scope]) +
      '<div class="block">' +
      leaders.map(genreLine).join("") +
      "</div>";
  }
  if (d === "genre") {
    h = nameFor(s.genre);
    body =
      sub(h === "Unclassified" ? "All history" :
        (pct[known.indexOf(h)] || 0) +
          "% of listening time • " +
          periods[s.scope],
      ) +
      (h === "Unclassified"
        ? '<div class="genre-scan" role="status">' + scanStatus() + "</div>"
        : "") +
      (model.selected === s.genre
        ? s.songs.map((j) => song(s, j)).join("") || sub("No songs left in this group.")
        : sub("Loading…"));
  }
  if (d === "journal") {
    h = "Day journal";
    body =
      sub(model.date) +
      (model.journal
        ? s.journal.map((j) => song(s, j, escapeText(items[j].start))).join("")
        : sub("Loading…"));
  }
  if (d === "artist") {
    h = escapeText(s.artist);
    body =
      feed
        .filter((j) => items[j].artist === s.artist)
        .map((j) => song(s, j))
        .join("") || sub("No ranked songs in this period");
  }
  return (
    '<div class="shade"><section class="sheet" role="dialog" aria-modal="true" aria-label="' +
    h +
    '"><div class="paper"><div class="handle"></div>' +
    line("<h2>" + h + "</h2>", close) +
    body +
    "</div></section></div>"
  );
}
function attachPagination() {
  sc().onscroll = null;
  if (s.tab === 1 && model.more)
    sc().onscroll = function () {
      if (this.scrollHeight - this.scrollTop - this.clientHeight < 350) {
        this.onscroll = null;
        send("more");
      }
    };
}
let updatePhase = "IDLE", updatePercent = 0;
function updateBadge(phase = updatePhase, percent = updatePercent) {
  updatePhase = phase;
  updatePercent = percent;
  const button = $("header [data-go=update]");
  if (!button) return;
  const label = {AVAILABLE:"Update available",READY:"Ready to install",ERROR:"Update needs attention",
    CHECKING:"Checking for updates",UP_TO_DATE:"Up to date",DOWNLOADING:"Downloading "+percent+" percent"};
  button.setAttribute("aria-label", label[phase] || "Check for updates");
  button.classList.toggle("update-alert", ["AVAILABLE","READY","ERROR"].includes(phase));
  if (phase === "DOWNLOADING") {
    button.innerHTML = '<svg width="22" height="22" viewBox="0 0 24 24"><circle cx="12" cy="12" r="10" fill="none" stroke="#ffbf57" stroke-width="2" pathLength="100" stroke-dasharray="'+percent+' 100" transform="rotate(-90 12 12)"/></svg>';
  } else if (button.querySelector("circle[pathLength]")) button.innerHTML = ico("update",19);
}
function draw(keep = true, refreshing = false) {
  scrubbing=false;
  send("overlay",!!s.detail);
  let y = keep ? sc()?.scrollTop || 0 : s.offset[s.tab],
    el = s.el;
  s.dirty = false;
  dismiss();
  el.className = "phone c1 rev d1 mix" + (s.light ? " light" : "");
  el.classList.toggle("with-player", !!s.tab && live);
  el.innerHTML =
    "<header><b>" +
    mark +
    "AfterTaste</b>" +
    btn(
      ico(s.light ? "moon" : "sun", 19),
      "mode",
      "",
      s.light ? "Use Midnight" : "Use Daylight",
    ) +
    btn(ico("info", 19), "info", "", "Tracking info") +
    btn(ico("update", 19), "update", "", "Updates") +
    '</header><div class="scroll">' +
    [today, historyPage, analytics, taste][s.tab]() +
    "</div>" +
    (s.tab && live ? mini(s) : "") +
    "<nav>" +
    tabs
      .map((x, i) => btn(ico(x) + x, "tab" + i, i == s.tab ? "active" : ""))
      .join("") +
    "</nav>";
  if (s.tab == 1) sc().querySelector("input").value = s.q;
  seek();
  sc().scrollTop = y;
  if (s.tab === 0) {
    sc().querySelector(".seek").disabled = !model.canSeek;
    sc()
      .querySelector(".seekArea")
      .classList.toggle("disabled", !model.canSeek);
  }
  attachPagination();
  lens(s);
  updateBadge();
  s.pending = false;
  if (s.detail) renderOverlay(refreshing);
}
function show(detail) {
  if (s.detail) s.stack.push(s.detail);
  s.detail = detail;
  send("overlay", true);
  renderOverlay();
}
function goBack() {
  if (menuOwner) {
    dismiss();
    send("overlay", !!s.detail);
    if (deferred) receive(deferred);
    return;
  }
  if (!s.detail) {
    send("overlay",false);send("tab", 0);
    return;
  }
  if (s.detail === "genre" || s.detail === "journal") send(s.detail);
  s.detail = s.stack.pop() || "";
  if (deferred) {
    send("overlay", !!s.detail);
    receive(deferred);
    return;
  }
  send("overlay", !!s.detail);
  renderOverlay();
}
function act(s, g, anchor) {
  let a = g.replace(/[0-9]+$/, ""),
    n = Number(g.substring(a.length));
  dismiss();
  send("overlay", !!s.detail);
  function choosePlayer() {
    if (!model.access) return send("access");
    popup(anchor, musicOptions, "launch");
    send("overlay", true);
  }
  switch (a) {
    case "tab":
      s.offset[s.tab] = sc().scrollTop;
      if (n === s.tab) {
        sc().scrollTo({ top: 0, behavior: "smooth" });
        return;
      }
      if (!n) s.offset[0] = 0;
      return send("tab", n);
    case "mode":
      return send("theme");
    case "update":
      send("update");
      return show("updates");
    case "updateAction":
    case "access":
    case "scan":
      return send(a);
    case "play":
      return !live || !model.canPlay
        ? choosePlayer()
        : send("command", "PLAY_PAUSE");
    case "prev":
      if (model.canPrev) send("command", "PREVIOUS");
      return;
    case "next":
      if (model.canNext) send("command", "NEXT");
      return;
    case "repeat":
      return send("command", "REPEAT");
    case "raw":
      return send("photo", s.raw);
    case "palette":
    case "info":
    case "liked":
    case "all":
      return show(a);
    case "paint":
    case "restore":
      goBack();
      return send("scene", a === "paint" ? backgrounds[n].id : "");
    case "track":
    case "choose":
      if (!n && !live) return choosePlayer();
      s.track = n;
      s.selectedId = items[n].id;
      return show("track");
    case "player":
      return send(n === 0 ? "spotify" : "open", s.selectedId);
    case "launch":
      return send(n === 0 ? "spotify" : "open", live ? items[0].id : "");
    case "like":
      return send("like", items[n].id + ":" + !s.likes[n]);
    case "edit":
      s.pick = Math.max(0, model.genres.indexOf(items[s.track].genre));
      return show("edit");
    case "pick":
      s.pick = n;
      $(".sheet > .paper .tag").outerHTML = choices(
        model.genres.map(escapeText),
        n,
        "pick",
      );
      $(".sheet > .paper input").value = "";
      return;
    case "save": {
      const name = $(".sheet > .paper input").value.trim() || model.genres[s.pick];
      if (name) {
        send("edit", s.selectedId + ":" + name);
        goBack();
      }
      return;
    }
    case "goal":
      s.draft = s.goal;
      return show(a);
    case "done":
      send("goal", s.draft);
      return goBack();
    case "days":
      s.days = !s.days;
      break;
    case "earlier":
      s.page += 7;
      break;
    case "later":
      s.page -= 7;
      break;
    case "range":
      s.page = 0;
      return send(a, n);
    case "sort":
      return send(a, n);
    case "day":
      return send(a, model.days.slice(s.page, s.page + 7).reverse()[n][0]);
    case "clear":
      return send("day");
    case "journal":
      send(a, model.date);
      return show(a);
    case "reset":
      clearTimeout(searchTimer);
      return send("search");
    case "year":
      return send(a, model.years[n]);
    case "month":
    case "week":
    case "slot":
    case "section":
      s[a] = n;
      break;
    case "scope":
      s.slot = null;
      return send(a, n);
    case "unclassified":
    case "genre":
      s.genre = a === "unclassified" ? "Other" : model.slices[n][0];
      send("genre", s.genre);
      return show("genre");
    case "artist":
      s.artist = model.artists[n][0];
      return show(a);
    case "story":
      if (s.detail === "story") return chapter(n);
      s.slide = n;
      return show(a);
    case "share":
      return saveCard();
    case "close":
      return goBack();
  }
  draw();
}
s.el.addEventListener("click", (e) => {
  if (e.target.closest(".optic,.prism")) return;
  if (menuOwner && !e.target.closest(".menu")) return goBack();
  let list = e.target.closest("[data-list]");
  if (list) {
    popup(list);
    send("overlay", !!menuOwner || !!s.detail);
    return;
  }
  const hit = e.target.closest("[data-go]");
  if (hit) act(s, hit.dataset.go, hit);
  else if (e.target.matches(".shade")) goBack();
  else {
    dismiss();
    send("overlay", !!s.detail);
    if (deferred) receive(deferred);
  }
});
s.el.oninput = (e) => {
  if (e.target.closest(".optic,.prism")) return;
  let v = e.target;
  if (v.type === "search") {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => send("search", v.value), 180);
  } else if (v.matches(".seek")) {
    scrubbing = true;
    s.pos = +v.value;
    seek();
  } else if (v.type === "range") {
    s.draft = +v.value;
    $(".sheet > .paper .big").textContent = s.draft + " min";
    v.parentElement.style.setProperty(
      "--progress",
      ((s.draft - 15) / 345) * 100 + "%",
    );
  }
};
s.el.onchange = (e) => {
  if (e.target.closest(".optic,.prism")) return;
  if (e.target.matches(".seek")) {
    scrubbing = false;
    seekUntil = performance.now() + 700;
    send("seek", Math.round(+e.target.value * 1000));
    if(deferred)receive(deferred);
  }
};
let origin;
s.el.onpointercancel = () => {
  scrubbing = false;
  origin = null;
  if(deferred) receive(deferred);
};
s.el.onpointerdown = (e) => {
  origin =
    e.target.closest(".story") && !e.target.closest("button")
      ? [e.clientX, e.clientY]
      : null;
};
s.el.onpointerup = (e) => {
  const point = origin;
  origin = null;
  if (!point || !e.target.closest(".story")) return;
  const dx = e.clientX - point[0],
    dy = e.clientY - point[1];
  if (Math.abs(dx) > 55 && Math.abs(dx) > 1.5 * Math.abs(dy))
    chapter(s.slide + (dx < 0 ? 1 : -1));
};
filters();
surface();
