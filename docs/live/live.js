(() => {
  const DEFAULT_DB_URL = "https://kacpify-live-default-rtdb.europe-west1.firebasedatabase.app";
  const DEFAULT_API_KEY = "AIzaSyDwaaUvNxdapp_oJUmCn2xP-8sPlkaqXfs";
  const STORAGE_KEY = "kacpify_live_owner_cfg_v3";
  const SESSION_KEY = "kacpify_live_owner_session_v3";
  const LIVE_WINDOW_MS = 120_000;
  const RECENT_WINDOW_MS = 15 * 60_000;

  // DOM
  const authGate = document.getElementById("auth-gate");
  const dashboard = document.getElementById("dashboard");
  const authForm = document.getElementById("auth-form");
  const authSubmit = document.getElementById("auth-submit");
  const authError = document.getElementById("auth-error");
  const authTabs = document.querySelectorAll(".auth-tab");
  const emailFields = document.getElementById("mode-email-fields");
  const tokenFields = document.getElementById("mode-token-fields");

  const inputDbUrl = document.getElementById("input-db-url");
  const inputApiKey = document.getElementById("input-api-key");
  const inputEmail = document.getElementById("input-email");
  const inputPassword = document.getElementById("input-password");
  const inputToken = document.getElementById("input-token");

  const mainTabsWrap = document.getElementById("main-tabs");
  const mainTabs = document.querySelectorAll(".main-tab");
  const connPill = document.getElementById("conn-pill");
  const connText = document.getElementById("conn-text");
  const refreshBtn = document.getElementById("refresh-btn");
  const logoutBtn = document.getElementById("logout-btn");
  const lastSyncLabel = document.getElementById("last-sync-label");

  const viewLive = document.getElementById("view-live");
  const viewProfiles = document.getElementById("view-profiles");
  const viewLeaderboards = document.getElementById("view-leaderboards");
  const viewProfileDetail = document.getElementById("view-profile-detail");

  const kpiPlaying = document.getElementById("kpi-playing");
  const kpiRecent = document.getElementById("kpi-recent");
  const kpiTotal = document.getElementById("kpi-total");
  const kpiTopTrack = document.getElementById("kpi-top-track");

  const searchInput = document.getElementById("search-input");
  const filterPills = document.querySelectorAll(".pill");
  const listenersGrid = document.getElementById("listeners-grid");
  const emptyState = document.getElementById("empty-state");

  const profilesSearch = document.getElementById("profiles-search");
  const profilesSort = document.getElementById("profiles-sort");
  const profilesGrid = document.getElementById("profiles-grid");
  const profilesEmpty = document.getElementById("profiles-empty");

  const lbSummaryLabel = document.getElementById("lb-summary-label");
  const leaderboardsGrid = document.getElementById("leaderboards-grid");

  const profileBackBtn = document.getElementById("profile-back-btn");
  const exportProfileBtn = document.getElementById("export-profile-btn");
  const profileSpotifyLink = document.getElementById("profile-spotify-link");
  const profileDetailRoot = document.getElementById("profile-detail-root");

  // State
  let authMode = "email";
  let session = null;
  let listenersMap = {};
  let activeView = "live"; // live | profiles | leaderboards | detail
  let previousListView = "live";
  let currentFilter = "all";
  let selectedUid = null;
  let profileSubTab = "overview"; // overview | replayed | artists | playlists | liked | history | library
  let selectedPlaylistIndex = 0;
  let innerSearchQuery = "";

  let eventSource = null;
  let pollTimer = 0;
  let tickTimer = 0;
  let tokenRefreshTimer = 0;

  // Helpers
  const cleanUrl = (u) => (u || DEFAULT_DB_URL).trim().replace(/\/+$/, "");
  const safeHttpUrl = (u) => (typeof u === "string" && /^https?:\/\//i.test(u.trim()) ? u.trim() : "");

  const fmtTime = (ms) => {
    const s = Math.max(0, Math.floor((ms || 0) / 1000));
    const m = Math.floor(s / 60);
    const rem = s % 60;
    return `${m}:${rem < 10 ? "0" : ""}${rem}`;
  };

  const fmtMinutes = (mins) => {
    const m = Math.max(0, Math.round(Number(mins) || 0));
    if (m < 60) return `${m}m`;
    const h = Math.floor(m / 60);
    const rem = m % 60;
    return rem > 0 ? `${h}h ${rem}m` : `${h}h`;
  };

  const fmtAgo = (tsMs) => {
    if (!tsMs) return "unknown";
    const diff = Math.max(0, Date.now() - tsMs);
    if (diff < 15_000) return "just now";
    if (diff < 60_000) return `${Math.floor(diff / 1000)}s ago`;
    if (diff < 3600_000) return `${Math.floor(diff / 60_000)}m ago`;
    if (diff < 86400_000) return `${Math.floor(diff / 3600_000)}h ago`;
    return `${Math.floor(diff / 86400_000)}d ago`;
  };

  const isLiveListener = (rec, nowMs) => {
    if (!rec || !rec.isPlaying || !rec.track) return false;
    return nowMs - (rec.updatedAtMs || 0) <= LIVE_WINDOW_MS;
  };

  // Unified normalized view over both v2.0.1/v2.0.2 records and v2.0.3 full `profile` records
  function normalizeRecord(uid, raw) {
    const rec = { uid, ...(raw || {}) };
    const p = (rec.profile && typeof rec.profile === "object") ? rec.profile : {};
    const stats = (p.stats && typeof p.stats === "object")
      ? p.stats
      : ((rec.stats && typeof rec.stats === "object") ? rec.stats : {});

    const playlists = Array.isArray(p.playlists)
      ? p.playlists
      : (Array.isArray(rec.playlists) ? rec.playlists : []);
    const mostReplayed = Array.isArray(p.mostReplayed)
      ? p.mostReplayed
      : (Array.isArray(rec.topTracks) ? rec.topTracks.map((t) => ({ ...t, playCount: t.playCount || 0 })) : []);
    const topArtists = Array.isArray(p.topArtists)
      ? p.topArtists
      : (Array.isArray(rec.followedArtists) ? rec.followedArtists.map((a) => ({ ...a, playCount: 0 })) : []);
    const followedArtists = Array.isArray(p.followedArtists)
      ? p.followedArtists
      : (Array.isArray(rec.followedArtists) ? rec.followedArtists : []);
    const savedAlbums = Array.isArray(p.savedAlbums) ? p.savedAlbums : [];
    const likedSongs = Array.isArray(p.likedSongs) ? p.likedSongs : [];
    const spotifyTopTracks = Array.isArray(p.spotifyTopTracks) ? p.spotifyTopTracks : [];
    const topGenres = Array.isArray(p.topGenres) ? p.topGenres : [];
    const recentHistory = Array.isArray(p.recentHistory) && p.recentHistory.length > 0
      ? p.recentHistory
      : (Array.isArray(rec.recentTracks) ? rec.recentTracks : []);

    return {
      ...rec,
      _stats: stats,
      _playlists: playlists,
      _mostReplayed: mostReplayed,
      _topArtists: topArtists,
      _followedArtists: followedArtists,
      _savedAlbums: savedAlbums,
      _likedSongs: likedSongs,
      _spotifyTopTracks: spotifyTopTracks,
      _topGenres: topGenres,
      _recentHistory: recentHistory,
      _syncedAtMs: p.syncedAtMs || rec.updatedAtMs || 0
    };
  }

  function getAllNormalized() {
    return Object.entries(listenersMap || {})
      .filter(([, v]) => v && typeof v === "object")
      .map(([uid, v]) => normalizeRecord(uid, v));
  }

  const setConnStatus = (text, isWarn = false) => {
    if (!connPill || !connText) return;
    connPill.classList.remove("hidden");
    connPill.classList.toggle("warn", isWarn);
    connText.textContent = text;
  };

  const showError = (msg) => {
    if (!authError) return;
    authError.textContent = msg;
    authError.classList.toggle("hidden", !msg);
  };

  // Saved non-secret config
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "{}");
    if (saved.dbUrl && inputDbUrl) inputDbUrl.value = saved.dbUrl;
    if (saved.apiKey && inputApiKey) inputApiKey.value = saved.apiKey;
    if (saved.email && inputEmail) inputEmail.value = saved.email;
  } catch (_) {}

  // Auth tabs
  authTabs.forEach((tab) => {
    tab.addEventListener("click", () => {
      authMode = tab.dataset.mode || "email";
      authTabs.forEach((t) => {
        const active = t === tab;
        t.classList.toggle("active", active);
        t.setAttribute("aria-selected", active ? "true" : "false");
      });
      emailFields.classList.toggle("hidden", authMode !== "email");
      tokenFields.classList.toggle("hidden", authMode !== "token");
      showError("");
    });
  });

  // Main View Switching
  function setActiveView(view, pushHash = true) {
    activeView = view;
    if (view !== "detail") {
      previousListView = view;
      selectedUid = null;
      if (pushHash && location.hash) history.replaceState(null, "", location.pathname + location.search);
    }

    mainTabs.forEach((t) => {
      const match = (view === "detail" ? previousListView : view) === t.dataset.view;
      t.classList.toggle("active", match);
      t.setAttribute("aria-selected", match ? "true" : "false");
    });

    viewLive.classList.toggle("hidden", view !== "live");
    viewProfiles.classList.toggle("hidden", view !== "profiles");
    viewLeaderboards.classList.toggle("hidden", view !== "leaderboards");
    viewProfileDetail.classList.toggle("hidden", view !== "detail");

    renderCurrentView();
  }

  function openFullProfile(uid, startTab = "overview") {
    if (!listenersMap[uid]) return;
    selectedUid = uid;
    profileSubTab = startTab;
    selectedPlaylistIndex = 0;
    innerSearchQuery = "";
    const targetHash = `#profile/${encodeURIComponent(uid)}`;
    if (location.hash !== targetHash) history.pushState(null, "", targetHash);
    setActiveView("detail", false);
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  mainTabs.forEach((tab) => {
    tab.addEventListener("click", () => setActiveView(tab.dataset.view || "live"));
  });

  if (profileBackBtn) {
    profileBackBtn.addEventListener("click", () => {
      setActiveView(previousListView || "profiles");
    });
  }

  window.addEventListener("popstate", () => {
    if (!session) return;
    const m = location.hash.match(/^#profile\/(.+)$/);
    if (m) {
      const uid = decodeURIComponent(m[1]);
      if (listenersMap[uid]) {
        selectedUid = uid;
        setActiveView("detail", false);
        return;
      }
    }
    if (activeView === "detail") setActiveView(previousListView || "profiles", false);
  });

  // Firebase Auth REST
  async function signInWithFirebaseEmail(apiKey, email, password) {
    const res = await fetch(
      `https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${encodeURIComponent(apiKey)}`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email, password, returnSecureToken: true })
      }
    );
    const data = await res.json().catch(() => ({}));
    if (!res.ok || !data.idToken) {
      const code = (data.error && data.error.message) || `HTTP ${res.status}`;
      throw new Error(`Firebase sign-in failed: ${code}`);
    }
    return {
      idToken: data.idToken,
      refreshToken: data.refreshToken || "",
      expiresAtMs: Date.now() + (Number(data.expiresIn || 3600) * 1000)
    };
  }

  async function refreshIdTokenIfPossible() {
    if (!session || !session.apiKey || !session.refreshToken) return false;
    try {
      const res = await fetch(
        `https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(session.apiKey)}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/x-www-form-urlencoded" },
          body: `grant_type=refresh_token&refresh_token=${encodeURIComponent(session.refreshToken)}`
        }
      );
      const data = await res.json();
      if (!res.ok || !data.id_token) return false;
      session.idToken = data.id_token;
      session.refreshToken = data.refresh_token || session.refreshToken;
      session.expiresAtMs = Date.now() + (Number(data.expires_in || 3600) * 1000);
      sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
      return true;
    } catch (_) {
      return false;
    }
  }

  function buildListenersUrl() {
    const base = `${cleanUrl(session.dbUrl)}/listeners.json`;
    return session.idToken ? `${base}?auth=${encodeURIComponent(session.idToken)}` : base;
  }

  async function fetchSnapshotOnce() {
    const res = await fetch(buildListenersUrl(), { headers: { Accept: "application/json" } });
    if (res.status === 401 || res.status === 403) {
      throw new Error("Permission denied by Firebase Rules. Check your owner credentials or Database Rules.");
    }
    if (!res.ok) throw new Error(`Firebase read failed (HTTP ${res.status})`);
    const data = await res.json();
    listenersMap = (data && typeof data === "object") ? data : {};
    if (lastSyncLabel) lastSyncLabel.textContent = `Updated ${new Date().toLocaleTimeString()}`;
    renderCurrentView();
  }

  function applyRtdbPathUpdate(path, data) {
    if (!path || path === "/") {
      listenersMap = (data && typeof data === "object") ? data : {};
    } else {
      const parts = path.split("/").filter(Boolean);
      const uid = parts[0];
      if (!uid) return;
      if (parts.length === 1) {
        if (data === null) delete listenersMap[uid];
        else listenersMap[uid] = data;
      } else {
        if (!listenersMap[uid] || typeof listenersMap[uid] !== "object") listenersMap[uid] = {};
        let cursor = listenersMap[uid];
        for (let i = 1; i < parts.length - 1; i++) {
          if (!cursor[parts[i]] || typeof cursor[parts[i]] !== "object") cursor[parts[i]] = {};
          cursor = cursor[parts[i]];
        }
        const leaf = parts[parts.length - 1];
        if (data === null) delete cursor[leaf];
        else cursor[leaf] = data;
      }
    }
    if (lastSyncLabel) lastSyncLabel.textContent = `Live event • ${new Date().toLocaleTimeString()}`;
    renderCurrentView();
  }

  function stopRealtime() {
    if (eventSource) {
      eventSource.close();
      eventSource = null;
    }
    clearInterval(pollTimer);
    clearInterval(tickTimer);
    clearInterval(tokenRefreshTimer);
  }

  function startRealtime() {
    stopRealtime();
    setConnStatus("Live Stream");

    if ("EventSource" in window) {
      try {
        eventSource = new EventSource(buildListenersUrl());
        eventSource.addEventListener("put", (evt) => {
          setConnStatus("Live Stream");
          try {
            const payload = JSON.parse(evt.data);
            applyRtdbPathUpdate(payload.path, payload.data);
          } catch (_) {}
        });
        eventSource.addEventListener("patch", (evt) => {
          setConnStatus("Live Stream");
          try {
            const payload = JSON.parse(evt.data);
            if (payload.data && typeof payload.data === "object") {
              Object.entries(payload.data).forEach(([k, v]) => {
                const subPath = payload.path === "/" ? `/${k}` : `${payload.path}/${k}`;
                applyRtdbPathUpdate(subPath, v);
              });
            }
          } catch (_) {}
        });
        eventSource.addEventListener("auth_revoked", async () => {
          setConnStatus("Refreshing auth...", true);
          const ok = await refreshIdTokenIfPossible();
          if (ok) startRealtime();
          else signOut("Session expired — please sign in again.");
        });
        eventSource.onerror = () => {
          setConnStatus("Polling fallback", true);
        };
      } catch (_) {
        setConnStatus("Polling fallback", true);
      }
    }

    pollTimer = window.setInterval(() => {
      if (!eventSource || eventSource.readyState !== EventSource.OPEN) {
        fetchSnapshotOnce().catch(() => {});
      }
    }, 12_000);

    tickTimer = window.setInterval(updateLiveProgressTicks, 1_000);

    if (session && session.refreshToken) {
      tokenRefreshTimer = window.setInterval(async () => {
        const ok = await refreshIdTokenIfPossible();
        if (ok) startRealtime();
      }, 45 * 60_000);
    }
  }

  function updateLiveProgressTicks() {
    const nowMs = Date.now();
    document.querySelectorAll("[data-live-progress]").forEach((el) => {
      const uid = el.getAttribute("data-live-progress");
      const rec = listenersMap[uid];
      if (!rec || !rec.track) return;
      const durationMs = Math.max(1, Number(rec.track.durationMs || 0));
      const basePos = Number(rec.track.positionMs || 0);
      const elapsed = isLiveListener(rec, nowMs)
        ? Math.min(durationMs, basePos + Math.max(0, nowMs - Number(rec.updatedAtMs || nowMs)))
        : Math.min(durationMs, basePos);
      const pct = Math.max(0, Math.min(100, (elapsed / durationMs) * 100));
      const fill = el.querySelector(".progress-fill");
      const elapsedNode = el.querySelector("[data-elapsed]");
      if (fill) fill.style.width = `${pct.toFixed(1)}%`;
      if (elapsedNode) elapsedNode.textContent = fmtTime(elapsed);
    });
  }

  function makeAvatar(url, name, extraClass = "") {
    const safe = safeHttpUrl(url);
    if (safe) {
      const img = document.createElement("img");
      img.className = `avatar ${extraClass}`.trim();
      img.src = safe;
      img.alt = name || "Listener";
      img.loading = "lazy";
      return img;
    }
    const div = document.createElement("div");
    div.className = `avatar ${extraClass}`.trim();
    div.textContent = ((name || "K").trim()[0] || "K").toUpperCase();
    return div;
  }

  function makeStatusBadge(rec, nowMs) {
    const live = isLiveListener(rec, nowMs);
    const badge = document.createElement("span");
    badge.className = `status-badge${live ? " live" : ""}`;
    const dot = document.createElement("span");
    dot.className = "dot";
    const lbl = document.createElement("span");
    lbl.textContent = live
      ? "Listening Now"
      : rec.status === "paused"
        ? "Paused"
        : `Idle • ${fmtAgo(rec.updatedAtMs)}`;
    badge.append(dot, lbl);
    return badge;
  }

  function buildNowPlayingBlock(rec, nowMs, isLarge = false) {
    const live = isLiveListener(rec, nowMs);
    const npBox = document.createElement("div");
    npBox.className = "now-playing-box";

    const artUrl = safeHttpUrl(rec.track.thumbnailUrl);
    if (artUrl) {
      const art = document.createElement("img");
      art.className = `cover-art${isLarge ? " lg" : ""}`;
      art.src = artUrl;
      art.alt = rec.track.title;
      art.loading = "lazy";
      npBox.appendChild(art);
    }

    const meta = document.createElement("div");
    meta.className = "track-meta";

    const spId = typeof rec.track.spotifyId === "string" ? rec.track.spotifyId.trim() : "";
    const titleEl = spId ? document.createElement("a") : document.createElement("div");
    titleEl.className = "track-title";
    titleEl.textContent = rec.track.title;
    if (spId) {
      titleEl.href = `https://open.spotify.com/track/${encodeURIComponent(spId)}`;
      titleEl.target = "_blank";
      titleEl.rel = "noopener noreferrer";
      titleEl.addEventListener("click", (e) => e.stopPropagation());
    }

    const artistEl = document.createElement("div");
    artistEl.className = "track-artist";
    artistEl.textContent = [rec.track.artist, rec.track.album].filter(Boolean).join(" • ");

    const ctxEl = document.createElement("div");
    ctxEl.className = "track-context";
    ctxEl.textContent = rec.contextTitle ? `From ${rec.contextTitle}` : "Kacpify";
    meta.append(titleEl, artistEl, ctxEl);

    const durationMs = Number(rec.track.durationMs || 0);
    if (durationMs > 0) {
      const basePos = Number(rec.track.positionMs || 0);
      const elapsed = live
        ? Math.min(durationMs, basePos + Math.max(0, nowMs - Number(rec.updatedAtMs || nowMs)))
        : Math.min(durationMs, basePos);
      const pct = Math.max(0, Math.min(100, (elapsed / durationMs) * 100));

      const progWrap = document.createElement("div");
      progWrap.className = "progress-wrap";
      progWrap.setAttribute("data-live-progress", rec.uid);

      const bar = document.createElement("div");
      bar.className = "progress-bar";
      const fill = document.createElement("div");
      fill.className = "progress-fill";
      fill.style.width = `${pct.toFixed(1)}%`;
      bar.appendChild(fill);

      const times = document.createElement("div");
      times.className = "progress-times";
      const elLeft = document.createElement("span");
      elLeft.setAttribute("data-elapsed", "1");
      elLeft.textContent = fmtTime(elapsed);
      const elRight = document.createElement("span");
      elRight.textContent = fmtTime(durationMs);
      times.append(elLeft, elRight);

      progWrap.append(bar, times);
      meta.appendChild(progWrap);
    }

    npBox.appendChild(meta);
    return npBox;
  }

  function makeItemRow({ title, sub, thumb, right, rightAccent = false, round = false, href = "", barPct = null }) {
    const el = href ? document.createElement("a") : document.createElement("div");
    el.className = "item-row";
    if (href) {
      el.href = href;
      el.target = "_blank";
      el.rel = "noopener noreferrer";
    }
    const safeThumb = safeHttpUrl(thumb);
    if (safeThumb) {
      const img = document.createElement("img");
      img.className = `item-thumb${round ? " round" : ""}`;
      img.src = safeThumb;
      img.alt = title;
      img.loading = "lazy";
      el.appendChild(img);
    } else {
      const fb = document.createElement("div");
      fb.className = `item-thumb${round ? " round" : ""}`;
      fb.textContent = (title[0] || "♪").toUpperCase();
      el.appendChild(fb);
    }

    const info = document.createElement("div");
    info.className = "item-info";
    const t = document.createElement("div");
    t.className = "item-title";
    t.textContent = title;
    const s = document.createElement("div");
    s.className = "item-sub";
    s.textContent = sub;
    info.append(t, s);

    if (barPct !== null) {
      const track = document.createElement("div");
      track.className = "lb-bar-track";
      const fill = document.createElement("div");
      fill.className = "lb-bar-fill";
      fill.style.width = `${Math.max(4, Math.min(100, barPct)).toFixed(1)}%`;
      track.appendChild(fill);
      info.appendChild(track);
    }

    el.appendChild(info);

    if (right) {
      const r = document.createElement("span");
      r.className = `item-right${rightAccent ? " accent" : ""}`;
      r.textContent = right;
      el.appendChild(r);
    }
    return el;
  }

  function renderCurrentView() {
    if (activeView === "live") renderLiveFeed();
    else if (activeView === "profiles") renderProfilesTab();
    else if (activeView === "leaderboards") renderLeaderboardsTab();
    else if (activeView === "detail") renderProfileDetail();
  }

  // ==================== VIEW 1: LIVE FEED ====================
  function renderLiveFeed() {
    const nowMs = Date.now();
    const entries = getAllNormalized();
    const liveList = entries.filter((r) => isLiveListener(r, nowMs));
    const activeRecentCount = entries.filter((r) => nowMs - (r.updatedAtMs || 0) <= RECENT_WINDOW_MS).length;

    kpiPlaying.textContent = String(liveList.length);
    kpiRecent.textContent = String(activeRecentCount);
    kpiTotal.textContent = String(entries.length);

    const trackCounts = new Map();
    liveList.forEach((r) => {
      const label = r.track && r.track.title ? `${r.track.title} — ${r.track.artist || ""}` : "";
      if (label) trackCounts.set(label, (trackCounts.get(label) || 0) + 1);
    });
    let topTrackLabel = "—";
    let topTrackMax = 0;
    trackCounts.forEach((count, label) => {
      if (count > topTrackMax) {
        topTrackMax = count;
        topTrackLabel = count > 1 ? `${label} (${count})` : label;
      }
    });
    kpiTopTrack.textContent = topTrackLabel;

    const q = (searchInput && searchInput.value || "").trim().toLowerCase();
    const filtered = entries
      .filter((r) => {
        const live = isLiveListener(r, nowMs);
        if (currentFilter === "playing" && !live) return false;
        if (currentFilter === "idle" && live) return false;
        if (!q) return true;
        const hay = [
          r.displayName,
          r.uid,
          r.deviceLabel,
          r.contextTitle,
          r.track && r.track.title,
          r.track && r.track.artist,
          ...r._playlists.map((p) => p && p.title)
        ].filter(Boolean).join(" ").toLowerCase();
        return hay.includes(q);
      })
      .sort((a, b) => {
        const aLive = isLiveListener(a, nowMs) ? 1 : 0;
        const bLive = isLiveListener(b, nowMs) ? 1 : 0;
        if (aLive !== bLive) return bLive - aLive;
        return (b.updatedAtMs || 0) - (a.updatedAtMs || 0);
      });

    listenersGrid.textContent = "";
    emptyState.classList.toggle("hidden", filtered.length > 0);

    filtered.forEach((rec) => {
      const live = isLiveListener(rec, nowMs);
      const card = document.createElement("article");
      card.className = `listener-card${live ? " is-live" : ""}`;
      card.addEventListener("click", () => openFullProfile(rec.uid));

      const head = document.createElement("div");
      head.className = "listener-head";

      const ident = document.createElement("div");
      ident.className = "user-ident";
      ident.appendChild(makeAvatar(rec.avatarUrl, rec.displayName));

      const nameBox = document.createElement("div");
      nameBox.style.minWidth = "0";
      const nEl = document.createElement("div");
      nEl.className = "user-name";
      nEl.textContent = rec.displayName || rec.uid;
      const sEl = document.createElement("div");
      sEl.className = "user-sub";
      sEl.textContent = `@${rec.uid} • ${fmtAgo(rec.updatedAtMs)}`;
      nameBox.append(nEl, sEl);
      ident.appendChild(nameBox);

      head.append(ident, makeStatusBadge(rec, nowMs));
      card.appendChild(head);

      if (rec.track && rec.track.title) {
        card.appendChild(buildNowPlayingBlock(rec, nowMs, false));
      }

      const foot = document.createElement("div");
      foot.className = "card-foot";

      const chips = document.createElement("div");
      chips.className = "chip-row";
      const mins = Number(rec._stats.totalListeningMinutes || 0);
      if (mins > 0) {
        const c = document.createElement("span");
        c.className = "meta-chip";
        c.textContent = fmtMinutes(mins);
        chips.appendChild(c);
      }
      if (rec._playlists.length > 0) {
        const c = document.createElement("span");
        c.className = "meta-chip";
        c.textContent = `${rec._playlists.length} playlists`;
        chips.appendChild(c);
      }
      if (rec.deviceLabel) {
        const c = document.createElement("span");
        c.className = "meta-chip";
        c.textContent = rec.deviceLabel;
        chips.appendChild(c);
      }
      foot.appendChild(chips);

      const hint = document.createElement("span");
      hint.className = "open-profile-hint";
      hint.textContent = "Open full profile →";
      foot.appendChild(hint);

      card.appendChild(foot);
      listenersGrid.appendChild(card);
    });
  }

  // ==================== VIEW 2: PROFILES DIRECTORY TAB ====================
  function renderProfilesTab() {
    const nowMs = Date.now();
    const q = (profilesSearch && profilesSearch.value || "").trim().toLowerCase();
    const sortBy = (profilesSort && profilesSort.value) || "minutes";

    const list = getAllNormalized()
      .filter((r) => {
        if (!q) return true;
        const hay = [
          r.displayName,
          r.uid,
          r.deviceLabel,
          r._stats.mostReplayedTitle,
          r._stats.favoriteArtistName,
          ...r._topArtists.map((a) => a && a.name),
          ...r._playlists.map((p) => p && p.title)
        ].filter(Boolean).join(" ").toLowerCase();
        return hay.includes(q);
      })
      .sort((a, b) => {
        if (sortBy === "plays") return (b._stats.totalPlays || 0) - (a._stats.totalPlays || 0);
        if (sortBy === "recent") return (b.updatedAtMs || 0) - (a.updatedAtMs || 0);
        if (sortBy === "library") {
          return ((b._stats.likedSongsCount || 0) + b._playlists.length) -
            ((a._stats.likedSongsCount || 0) + a._playlists.length);
        }
        return (b._stats.totalListeningMinutes || 0) - (a._stats.totalListeningMinutes || 0);
      });

    profilesGrid.textContent = "";
    profilesEmpty.classList.toggle("hidden", list.length > 0);

    list.forEach((rec) => {
      const live = isLiveListener(rec, nowMs);
      const card = document.createElement("article");
      card.className = `profile-dir-card${live ? " is-live" : ""}`;
      card.addEventListener("click", () => openFullProfile(rec.uid));

      const head = document.createElement("div");
      head.className = "listener-head";

      const ident = document.createElement("div");
      ident.className = "user-ident";
      ident.appendChild(makeAvatar(rec.avatarUrl, rec.displayName));

      const nameBox = document.createElement("div");
      nameBox.style.minWidth = "0";
      const nEl = document.createElement("div");
      nEl.className = "user-name";
      nEl.textContent = rec.displayName || rec.uid;
      const sEl = document.createElement("div");
      sEl.className = "user-sub";
      sEl.textContent = `@${rec.uid} • ${rec.deviceLabel || "Android"} • v${rec.appVersion || "2.0"}`;
      nameBox.append(nEl, sEl);
      ident.appendChild(nameBox);

      head.append(ident, makeStatusBadge(rec, nowMs));
      card.appendChild(head);

      // 4 Mini Metrics
      const metrics = document.createElement("div");
      metrics.className = "dir-metrics";
      [
        [fmtMinutes(rec._stats.totalListeningMinutes || 0), "Time Spent"],
        [String(rec._stats.totalPlays || 0), "Plays"],
        [String(rec._stats.likedSongsCount || rec._likedSongs.length || 0), "Liked"],
        [String(rec._playlists.length || rec._stats.playlistsCount || 0), "Playlists"]
      ].forEach(([val, lbl]) => {
        const m = document.createElement("div");
        m.className = "dir-metric";
        const st = document.createElement("strong");
        st.textContent = val;
        const sp = document.createElement("span");
        sp.textContent = lbl;
        m.append(st, sp);
        metrics.appendChild(m);
      });
      card.appendChild(metrics);

      // Highlights: #1 Most Replayed Song & #1 Favorite Artist
      const topSong = rec._mostReplayed[0];
      const favArt = rec._topArtists[0];
      const hi = document.createElement("div");
      hi.className = "dir-highlights";

      const h1 = document.createElement("div");
      h1.className = "dir-highlight";
      const h1l = document.createElement("div");
      h1l.className = "dir-highlight-lbl";
      h1l.textContent = "Most Replayed Song";
      const h1v = document.createElement("div");
      h1v.className = "dir-highlight-val";
      h1v.textContent = topSong
        ? `${topSong.title}${topSong.playCount ? ` (${topSong.playCount}×)` : ""}`
        : (rec._stats.mostReplayedTitle || "—");
      h1.append(h1l, h1v);

      const h2 = document.createElement("div");
      h2.className = "dir-highlight";
      const h2l = document.createElement("div");
      h2l.className = "dir-highlight-lbl";
      h2l.textContent = "Favorite Artist";
      const h2v = document.createElement("div");
      h2v.className = "dir-highlight-val";
      h2v.textContent = favArt ? favArt.name : (rec._stats.favoriteArtistName || "—");
      h2.append(h2l, h2v);

      hi.append(h1, h2);
      card.appendChild(hi);

      const foot = document.createElement("div");
      foot.className = "card-foot";
      const age = document.createElement("span");
      age.className = "user-sub";
      age.textContent = `Last seen ${fmtAgo(rec.updatedAtMs)}`;
      const open = document.createElement("span");
      open.className = "open-profile-hint";
      open.textContent = "View playlists & stats →";
      foot.append(age, open);
      card.appendChild(foot);

      profilesGrid.appendChild(card);
    });
  }

  // ==================== VIEW 3: LEADERBOARDS TAB ====================
  function renderLeaderboardsTab() {
    const entries = getAllNormalized();
    const totalMins = entries.reduce((acc, r) => acc + Number(r._stats.totalListeningMinutes || 0), 0);
    const totalPlays = entries.reduce((acc, r) => acc + Number(r._stats.totalPlays || 0), 0);
    lbSummaryLabel.textContent = `${entries.length} profiles • ${fmtMinutes(totalMins)} combined • ${totalPlays} total plays`;

    leaderboardsGrid.textContent = "";

    // 1. Most Minutes Listened
    const byMinutes = [...entries].sort((a, b) => (b._stats.totalListeningMinutes || 0) - (a._stats.totalListeningMinutes || 0));
    const maxMins = Math.max(1, Number((byMinutes[0] && byMinutes[0]._stats.totalListeningMinutes) || 1));
    const minCard = makeLeaderboardCard("Most Minutes Listened", byMinutes.slice(0, 10).map((r, i) => ({
      rank: i + 1,
      title: r.displayName || r.uid,
      sub: `${r._stats.totalPlays || 0} plays • @${r.uid}`,
      thumb: r.avatarUrl,
      round: true,
      val: fmtMinutes(r._stats.totalListeningMinutes || 0),
      pct: ((r._stats.totalListeningMinutes || 0) / maxMins) * 100,
      onClick: () => openFullProfile(r.uid, "overview")
    })));
    leaderboardsGrid.appendChild(minCard);

    // 2. Most Replayed Songs Across Everyone
    const replayedAll = [];
    entries.forEach((r) => {
      r._mostReplayed.forEach((t) => {
        if (t && t.title && (t.playCount || 0) > 0) {
          replayedAll.push({ ...t, ownerName: r.displayName || r.uid, ownerUid: r.uid });
        }
      });
    });
    replayedAll.sort((a, b) => (b.playCount || 0) - (a.playCount || 0));
    const maxPlays = Math.max(1, Number((replayedAll[0] && replayedAll[0].playCount) || 1));
    const songCard = makeLeaderboardCard("Most Replayed Songs", replayedAll.slice(0, 10).map((t, i) => ({
      rank: i + 1,
      title: t.title,
      sub: `${t.artist || ""} • by ${t.ownerName}`,
      thumb: t.thumbnailUrl,
      val: `${t.playCount}×`,
      pct: ((t.playCount || 0) / maxPlays) * 100,
      onClick: () => openFullProfile(t.ownerUid, "replayed")
    })));
    leaderboardsGrid.appendChild(songCard);

    // 3. Top Artists Across Kacpify
    const artistMap = new Map();
    entries.forEach((r) => {
      r._topArtists.forEach((a) => {
        if (!a || !a.name) return;
        const k = a.name.trim().toLowerCase();
        const prev = artistMap.get(k);
        if (!prev) {
          artistMap.set(k, {
            name: a.name,
            avatarUrl: a.avatarUrl || "",
            playCount: Number(a.playCount || 0),
            minutesSpent: Number(a.minutesSpent || 0),
            listeners: new Set([r.displayName || r.uid]),
            spotifyId: a.spotifyId || ""
          });
        } else {
          prev.playCount += Number(a.playCount || 0);
          prev.minutesSpent += Number(a.minutesSpent || 0);
          prev.listeners.add(r.displayName || r.uid);
          if (!prev.avatarUrl && a.avatarUrl) prev.avatarUrl = a.avatarUrl;
        }
      });
    });
    const topArtists = Array.from(artistMap.values())
      .sort((a, b) => (b.playCount - a.playCount) || (b.listeners.size - a.listeners.size));
    const maxArtPlays = Math.max(1, (topArtists[0] && topArtists[0].playCount) || 1);
    const artCard = makeLeaderboardCard("Top Favorite Artists", topArtists.slice(0, 10).map((a, i) => ({
      rank: i + 1,
      title: a.name,
      sub: `${a.listeners.size} listener(s)${a.minutesSpent ? ` • ${fmtMinutes(a.minutesSpent)}` : ""}`,
      thumb: a.avatarUrl,
      round: true,
      val: a.playCount > 0 ? `${a.playCount} plays` : `${a.listeners.size} fans`,
      pct: a.playCount > 0 ? (a.playCount / maxArtPlays) * 100 : 40,
      href: a.spotifyId ? `https://open.spotify.com/artist/${encodeURIComponent(a.spotifyId)}` : ""
    })));
    leaderboardsGrid.appendChild(artCard);

    // 4. Biggest Libraries (Liked Songs + Playlists)
    const byLib = [...entries].sort(
      (a, b) => ((b._stats.likedSongsCount || 0) + b._playlists.length) - ((a._stats.likedSongsCount || 0) + a._playlists.length)
    );
    const maxLib = Math.max(1, ((byLib[0] && byLib[0]._stats.likedSongsCount) || 0) + ((byLib[0] && byLib[0]._playlists.length) || 0));
    const libCard = makeLeaderboardCard("Biggest Spotify Libraries", byLib.slice(0, 10).map((r, i) => {
      const liked = Number(r._stats.likedSongsCount || 0);
      const pls = r._playlists.length || Number(r._stats.playlistsCount || 0);
      return {
        rank: i + 1,
        title: r.displayName || r.uid,
        sub: `${liked} liked songs • ${pls} playlists`,
        thumb: r.avatarUrl,
        round: true,
        val: `${liked + pls}`,
        pct: ((liked + pls) / maxLib) * 100,
        onClick: () => openFullProfile(r.uid, "playlists")
      };
    }));
    leaderboardsGrid.appendChild(libCard);
  }

  function makeLeaderboardCard(title, rows) {
    const card = document.createElement("section");
    card.className = "lb-card";
    const h = document.createElement("h3");
    h.textContent = title;
    card.appendChild(h);

    if (!rows.length) {
      const em = document.createElement("div");
      em.className = "empty-inline";
      em.textContent = "Waiting for opted-in profile stats...";
      card.appendChild(em);
      return card;
    }

    rows.forEach((r) => {
      const row = r.href ? document.createElement("a") : document.createElement("div");
      row.className = "lb-row";
      if (r.href) {
        row.href = r.href;
        row.target = "_blank";
        row.rel = "noopener noreferrer";
      } else if (r.onClick) {
        row.addEventListener("click", r.onClick);
      }

      const rk = document.createElement("span");
      rk.className = `lb-rank${r.rank <= 3 ? " top" : ""}`;
      rk.textContent = `#${r.rank}`;
      row.appendChild(rk);

      const safe = safeHttpUrl(r.thumb);
      if (safe) {
        const img = document.createElement("img");
        img.className = `item-thumb${r.round ? " round" : ""}`;
        img.src = safe;
        img.alt = r.title;
        img.loading = "lazy";
        row.appendChild(img);
      } else {
        const fb = document.createElement("div");
        fb.className = `item-thumb${r.round ? " round" : ""}`;
        fb.textContent = (r.title[0] || "♪").toUpperCase();
        row.appendChild(fb);
      }

      const mid = document.createElement("div");
      mid.className = "lb-bar-wrap";
      const t = document.createElement("div");
      t.className = "item-title";
      t.textContent = r.title;
      const s = document.createElement("div");
      s.className = "item-sub";
      s.textContent = r.sub;
      const track = document.createElement("div");
      track.className = "lb-bar-track";
      const fill = document.createElement("div");
      fill.className = "lb-bar-fill";
      fill.style.width = `${Math.max(4, Math.min(100, r.pct || 0)).toFixed(1)}%`;
      track.appendChild(fill);
      mid.append(t, s, track);

      const val = document.createElement("span");
      val.className = "lb-val";
      val.textContent = r.val;

      row.append(mid, val);
      card.appendChild(row);
    });
    return card;
  }

  // ==================== VIEW 4: FULL-PAGE LISTENER PROFILE ====================
  function renderProfileDetail() {
    if (!selectedUid || !listenersMap[selectedUid]) {
      setActiveView(previousListView || "profiles");
      return;
    }

    const rec = normalizeRecord(selectedUid, listenersMap[selectedUid]);
    const nowMs = Date.now();
    const st = rec._stats;

    profileSpotifyLink.href = `https://open.spotify.com/user/${encodeURIComponent(rec.uid)}`;
    profileSpotifyLink.classList.remove("hidden");

    exportProfileBtn.onclick = () => {
      const blob = new Blob([JSON.stringify(listenersMap[selectedUid], null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `kacpify-profile-${rec.uid}.json`;
      a.click();
      URL.revokeObjectURL(url);
    };

    profileDetailRoot.textContent = "";

    // 1. Hero Banner
    const banner = document.createElement("section");
    banner.className = "profile-banner";

    const top = document.createElement("div");
    top.className = "profile-banner-top";

    const ident = document.createElement("div");
    ident.className = "profile-banner-ident";
    ident.appendChild(makeAvatar(rec.avatarUrl, rec.displayName, "xl"));

    const info = document.createElement("div");
    info.style.minWidth = "0";
    const nm = document.createElement("h1");
    nm.className = "profile-banner-name";
    nm.textContent = rec.displayName || rec.uid;
    const meta = document.createElement("div");
    meta.className = "profile-banner-meta";
    meta.textContent = `@${rec.uid} • ${rec.deviceLabel || "Android"} • Kacpify v${rec.appVersion || "2.0"} • Active ${fmtAgo(rec.updatedAtMs)} • Profile synced ${fmtAgo(rec._syncedAtMs)}`;
    info.append(nm, meta);
    ident.appendChild(info);

    top.append(ident, makeStatusBadge(rec, nowMs));
    banner.appendChild(top);

    if (rec.track && rec.track.title) {
      banner.appendChild(buildNowPlayingBlock(rec, nowMs, true));
    }
    profileDetailRoot.appendChild(banner);

    // 2. 6 Highlight KPIs
    const topSong = rec._mostReplayed[0];
    const favArtist = rec._topArtists[0];
    const kpi6 = document.createElement("div");
    kpi6.className = "profile-kpi-6";
    [
      {
        lbl: "Total Time Spent",
        val: fmtMinutes(st.totalListeningMinutes || 0),
        sub: `${st.totalListeningMinutes || 0} minutes recorded`,
        accent: true
      },
      {
        lbl: "Total Plays",
        val: String(st.totalPlays || 0),
        sub: `${st.uniqueTracksPlayed || rec._mostReplayed.length || 0} unique tracks played`
      },
      {
        lbl: "Most Replayed Song",
        val: topSong ? topSong.title : (st.mostReplayedTitle || "—"),
        sub: topSong
          ? `${topSong.artist || ""} • ${topSong.playCount || 0}× plays (${fmtMinutes(topSong.minutesSpent || 0)})`
          : "No replays yet"
      },
      {
        lbl: "Favorite Artist",
        val: favArtist ? favArtist.name : (st.favoriteArtistName || "—"),
        sub: favArtist
          ? `${favArtist.playCount ? `${favArtist.playCount} plays • ` : ""}${favArtist.minutesSpent ? fmtMinutes(favArtist.minutesSpent) : (favArtist.genres && favArtist.genres[0]) || "Spotify Top Artist"}`
          : "—"
      },
      {
        lbl: "Spotify Library",
        val: `${st.likedSongsCount || rec._likedSongs.length || 0} Liked`,
        sub: `${rec._playlists.length || st.playlistsCount || 0} Playlists • ${rec._followedArtists.length || st.followedArtistsCount || 0} Artists`
      },
      {
        lbl: "Top Genre",
        val: (rec._topGenres[0] || st.topGenre || "—"),
        sub: rec._topGenres.slice(1, 4).join(" • ") || "From Spotify Wrapped"
      }
    ].forEach((item) => {
      const c = document.createElement("div");
      c.className = "pkpi-card";
      const l = document.createElement("div");
      l.className = "pkpi-lbl";
      l.textContent = item.lbl;
      const v = document.createElement("div");
      v.className = `pkpi-val${item.accent ? " accent" : ""}`;
      v.textContent = item.val;
      const s = document.createElement("div");
      s.className = "pkpi-sub";
      s.textContent = item.sub;
      c.append(l, v, s);
      kpi6.appendChild(c);
    });
    profileDetailRoot.appendChild(kpi6);

    // 3. Profile Sub-Tabs
    const subTabsEl = document.createElement("div");
    subTabsEl.className = "profile-subtabs";
    const subTabs = [
      ["overview", "Overview"],
      ["replayed", `Most Replayed (${rec._mostReplayed.length})`],
      ["artists", `Favorite Artists (${rec._topArtists.length})`],
      ["playlists", `Playlists & Tracks (${rec._playlists.length})`],
      ["liked", `Liked Songs (${rec._likedSongs.length})`],
      ["history", `History (${rec._recentHistory.length})`],
      ["library", `Albums & Follows (${rec._savedAlbums.length + rec._followedArtists.length})`]
    ];
    subTabs.forEach(([key, label]) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = `subtab${profileSubTab === key ? " active" : ""}`;
      btn.textContent = label;
      btn.addEventListener("click", () => {
        profileSubTab = key;
        innerSearchQuery = "";
        renderProfileDetail();
      });
      subTabsEl.appendChild(btn);
    });
    profileDetailRoot.appendChild(subTabsEl);

    // 4. Active Sub-Tab Body
    if (profileSubTab === "overview") renderProfileOverview(rec);
    else if (profileSubTab === "replayed") renderProfileMostReplayed(rec);
    else if (profileSubTab === "artists") renderProfileArtists(rec);
    else if (profileSubTab === "playlists") renderProfilePlaylists(rec);
    else if (profileSubTab === "liked") renderProfileLiked(rec);
    else if (profileSubTab === "history") renderProfileHistory(rec);
    else if (profileSubTab === "library") renderProfileLibrary(rec);
  }

  function renderProfileOverview(rec) {
    const grid = document.createElement("div");
    grid.className = "overview-grid";

    // Top 5 Most Replayed
    const p1 = makePanel("Most Replayed Songs", "See all →", () => { profileSubTab = "replayed"; renderProfileDetail(); });
    const list1 = document.createElement("div");
    list1.className = "track-list";
    const maxP = Math.max(1, Number((rec._mostReplayed[0] && rec._mostReplayed[0].playCount) || 1));
    if (!rec._mostReplayed.length) {
      list1.appendChild(makeEmptyInline("No play counts recorded yet."));
    } else {
      rec._mostReplayed.slice(0, 6).forEach((t, idx) => {
        list1.appendChild(makeItemRow({
          title: `${idx + 1}. ${t.title}`,
          sub: `${t.artist || ""}${t.minutesSpent ? ` • ${fmtMinutes(t.minutesSpent)}` : ""}`,
          thumb: t.thumbnailUrl,
          right: `${t.playCount || 0}×`,
          rightAccent: true,
          barPct: ((t.playCount || 0) / maxP) * 100,
          href: t.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(t.spotifyId)}` : ""
        }));
      });
    }
    p1.appendChild(list1);

    // Top 6 Favorite Artists
    const p2 = makePanel("Favorite Artists", "See all →", () => { profileSubTab = "artists"; renderProfileDetail(); });
    const list2 = document.createElement("div");
    list2.className = "track-list";
    if (!rec._topArtists.length) {
      list2.appendChild(makeEmptyInline("No top artists synced yet."));
    } else {
      rec._topArtists.slice(0, 6).forEach((a, idx) => {
        list2.appendChild(makeItemRow({
          title: `${idx + 1}. ${a.name}`,
          sub: (a.genres && a.genres.length ? a.genres.slice(0, 2).join(" • ") : (a.source || "Favorite Artist")),
          thumb: a.avatarUrl,
          round: true,
          right: a.playCount ? `${a.playCount} plays` : "Top",
          rightAccent: true,
          href: a.spotifyId ? `https://open.spotify.com/artist/${encodeURIComponent(a.spotifyId)}` : ""
        }));
      });
    }
    p2.appendChild(list2);

    // Playlists Preview (clickable straight to that playlist's tracklist!)
    const p3 = makePanel("Playlists", "Browse all tracks →", () => { profileSubTab = "playlists"; renderProfileDetail(); });
    const list3 = document.createElement("div");
    list3.className = "track-list";
    if (!rec._playlists.length) {
      list3.appendChild(makeEmptyInline("No playlists synced yet (available once user updates to v2.0.3)."));
    } else {
      rec._playlists.slice(0, 6).forEach((pl, idx) => {
        const trackCnt = Array.isArray(pl.tracks) && pl.tracks.length ? pl.tracks.length : (pl.totalTrackCount || 0);
        const row = makeItemRow({
          title: pl.title || "Playlist",
          sub: pl.subtitle || "Spotify Playlist",
          thumb: pl.thumbnailUrl,
          right: trackCnt ? `${trackCnt} tracks →` : "Inspect →",
          rightAccent: true
        });
        row.style.cursor = "pointer";
        row.addEventListener("click", () => {
          selectedPlaylistIndex = idx;
          profileSubTab = "playlists";
          renderProfileDetail();
        });
        list3.appendChild(row);
      });
    }
    p3.appendChild(list3);

    // Recent Plays Preview
    const p4 = makePanel("Recent Listening History", "Full history →", () => { profileSubTab = "history"; renderProfileDetail(); });
    const list4 = document.createElement("div");
    list4.className = "track-list";
    if (!rec._recentHistory.length) {
      list4.appendChild(makeEmptyInline("No recent plays yet."));
    } else {
      rec._recentHistory.slice(0, 6).forEach((item) => {
        list4.appendChild(makeItemRow({
          title: item.title || "Track",
          sub: item.artist || "",
          thumb: item.thumbnailUrl,
          right: fmtAgo(item.playedAtMs),
          href: item.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(item.spotifyId)}` : ""
        }));
      });
    }
    p4.appendChild(list4);

    grid.append(p1, p2, p3, p4);
    profileDetailRoot.appendChild(grid);
  }

  function renderProfileMostReplayed(rec) {
    const panel = makePanel("Most Replayed Tracks & Time Spent");
    const list = document.createElement("div");
    list.className = "track-list";
    const maxP = Math.max(1, Number((rec._mostReplayed[0] && rec._mostReplayed[0].playCount) || 1));

    if (!rec._mostReplayed.length) {
      list.appendChild(makeEmptyInline("No replayed tracks yet."));
    } else {
      rec._mostReplayed.forEach((t, idx) => {
        list.appendChild(makeItemRow({
          title: `#${idx + 1}  ${t.title}`,
          sub: [t.artist, t.album, t.lastPlayedAtMs ? `Last played ${fmtAgo(t.lastPlayedAtMs)}` : ""].filter(Boolean).join(" • "),
          thumb: t.thumbnailUrl,
          right: `${t.playCount || 0}× • ${fmtMinutes(t.minutesSpent || 0)}`,
          rightAccent: true,
          barPct: ((t.playCount || 0) / maxP) * 100,
          href: t.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(t.spotifyId)}` : ""
        }));
      });
    }
    panel.appendChild(list);
    profileDetailRoot.appendChild(panel);

    if (rec._spotifyTopTracks.length > 0) {
      const spPanel = makePanel("All-Time Spotify Wrapped Top Tracks");
      spPanel.style.marginTop = "16px";
      const spList = document.createElement("div");
      spList.className = "track-list";
      rec._spotifyTopTracks.forEach((t, idx) => {
        spList.appendChild(makeItemRow({
          title: `#${idx + 1}  ${t.title}`,
          sub: [t.artist, t.album].filter(Boolean).join(" • "),
          thumb: t.thumbnailUrl,
          right: t.durationMs ? fmtTime(t.durationMs) : "Spotify",
          href: t.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(t.spotifyId)}` : ""
        }));
      });
      spPanel.appendChild(spList);
      profileDetailRoot.appendChild(spPanel);
    }
  }

  function renderProfileArtists(rec) {
    const panel = makePanel("Favorite Artists");
    if (!rec._topArtists.length) {
      panel.appendChild(makeEmptyInline("No favorite artists synced yet."));
      profileDetailRoot.appendChild(panel);
      return;
    }
    const grid = document.createElement("div");
    grid.className = "artists-grid";
    rec._topArtists.forEach((a, idx) => {
      const card = a.spotifyId ? document.createElement("a") : document.createElement("div");
      card.className = "artist-card";
      if (a.spotifyId) {
        card.href = `https://open.spotify.com/artist/${encodeURIComponent(a.spotifyId)}`;
        card.target = "_blank";
        card.rel = "noopener noreferrer";
      }
      const safe = safeHttpUrl(a.avatarUrl);
      if (safe) {
        const img = document.createElement("img");
        img.className = "artist-avatar";
        img.src = safe;
        img.alt = a.name;
        img.loading = "lazy";
        card.appendChild(img);
      } else {
        const fb = document.createElement("div");
        fb.className = "artist-avatar";
        fb.textContent = (a.name[0] || "A").toUpperCase();
        card.appendChild(fb);
      }
      const nm = document.createElement("div");
      nm.className = "artist-name";
      nm.textContent = `#${idx + 1} ${a.name}`;
      const mt = document.createElement("div");
      mt.className = "artist-meta";
      mt.textContent = a.playCount
        ? `${a.playCount} plays • ${fmtMinutes(a.minutesSpent || 0)}`
        : ((a.genres && a.genres[0]) || "Spotify Top Artist");
      card.append(nm, mt);
      grid.appendChild(card);
    });
    panel.appendChild(grid);
    profileDetailRoot.appendChild(panel);
  }

  function renderProfilePlaylists(rec) {
    const playlists = rec._playlists;
    if (!playlists.length) {
      profileDetailRoot.appendChild(makeEmptyInline("No playlists synced yet for this profile (updates automatically once they open Kacpify v2.0.3)."));
      return;
    }
    if (selectedPlaylistIndex >= playlists.length) selectedPlaylistIndex = 0;
    const activePl = playlists[selectedPlaylistIndex];

    const explorer = document.createElement("div");
    explorer.className = "playlist-explorer";

    // Left Playlist Sidebar
    const sidebar = document.createElement("div");
    sidebar.className = "playlist-sidebar";
    playlists.forEach((pl, idx) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = `pl-card${idx === selectedPlaylistIndex ? " active" : ""}`;
      btn.addEventListener("click", () => {
        selectedPlaylistIndex = idx;
        innerSearchQuery = "";
        renderProfileDetail();
      });

      const safe = safeHttpUrl(pl.thumbnailUrl);
      if (safe) {
        const img = document.createElement("img");
        img.className = "item-thumb";
        img.src = safe;
        img.alt = pl.title || "Playlist";
        img.loading = "lazy";
        btn.appendChild(img);
      } else {
        const fb = document.createElement("div");
        fb.className = "item-thumb";
        fb.textContent = ((pl.title || "P")[0] || "P").toUpperCase();
        btn.appendChild(fb);
      }

      const info = document.createElement("div");
      info.className = "item-info";
      const t = document.createElement("div");
      t.className = "item-title";
      t.textContent = pl.title || "Playlist";
      const tracksArr = Array.isArray(pl.tracks) ? pl.tracks : [];
      const s = document.createElement("div");
      s.className = "item-sub";
      s.textContent = tracksArr.length > 0
        ? `${tracksArr.length} loaded tracks${pl.totalTrackCount > tracksArr.length ? ` of ${pl.totalTrackCount}` : ""}`
        : (pl.subtitle || "Spotify Playlist");
      info.append(t, s);
      btn.appendChild(info);
      sidebar.appendChild(btn);
    });

    // Right Playlist Tracklist Viewer
    const viewer = document.createElement("section");
    viewer.className = "playlist-viewer";

    const vHead = document.createElement("div");
    vHead.className = "pl-viewer-head";
    const safeCover = safeHttpUrl(activePl.thumbnailUrl);
    if (safeCover) {
      const img = document.createElement("img");
      img.className = "pl-viewer-cover";
      img.src = safeCover;
      img.alt = activePl.title || "";
      vHead.appendChild(img);
    } else {
      const fb = document.createElement("div");
      fb.className = "pl-viewer-cover";
      fb.textContent = ((activePl.title || "P")[0] || "P").toUpperCase();
      vHead.appendChild(fb);
    }

    const vMeta = document.createElement("div");
    vMeta.style.flex = "1";
    vMeta.style.minWidth = "0";
    const vt = document.createElement("h3");
    vt.className = "pl-viewer-title";
    vt.textContent = activePl.title || "Playlist";
    const vs = document.createElement("div");
    vs.className = "pl-viewer-sub";
    vs.textContent = activePl.subtitle || "Spotify Playlist";
    vMeta.append(vt, vs);
    vHead.appendChild(vMeta);

    if (activePl.spotifyId) {
      const spBtn = document.createElement("a");
      spBtn.className = "nav-btn accent-outline";
      spBtn.href = `https://open.spotify.com/playlist/${encodeURIComponent(activePl.spotifyId)}`;
      spBtn.target = "_blank";
      spBtn.rel = "noopener noreferrer";
      spBtn.textContent = "Open in Spotify ↗";
      vHead.appendChild(spBtn);
    }
    viewer.appendChild(vHead);

    const tracks = Array.isArray(activePl.tracks) ? activePl.tracks : [];
    if (tracks.length > 0) {
      const filterInput = document.createElement("input");
      filterInput.type = "search";
      filterInput.className = "search-input";
      filterInput.placeholder = `Search ${tracks.length} songs in "${activePl.title}"...`;
      filterInput.value = innerSearchQuery;
      filterInput.addEventListener("input", () => {
        innerSearchQuery = filterInput.value;
        renderPlaylistTracksOnly(tracksContainer, tracks);
      });
      viewer.appendChild(filterInput);
    }

    const tracksContainer = document.createElement("div");
    tracksContainer.className = "track-list";
    renderPlaylistTracksOnly(tracksContainer, tracks);
    viewer.appendChild(tracksContainer);

    explorer.append(sidebar, viewer);
    profileDetailRoot.appendChild(explorer);
  }

  function renderPlaylistTracksOnly(container, tracks) {
    container.textContent = "";
    if (!tracks.length) {
      container.appendChild(makeEmptyInline("Tracklist not loaded for this playlist (top 12 playlists include full tracklists in v2.0.3 — click 'Open in Spotify' above to view all songs)."));
      return;
    }
    const q = innerSearchQuery.trim().toLowerCase();
    const filtered = q
      ? tracks.filter((t) => `${t.title || ""} ${t.artist || ""} ${t.album || ""}`.toLowerCase().includes(q))
      : tracks;
    if (!filtered.length) {
      container.appendChild(makeEmptyInline("No songs in this playlist match your search."));
      return;
    }
    filtered.forEach((t, idx) => {
      container.appendChild(makeItemRow({
        title: `${idx + 1}. ${t.title || "Track"}`,
        sub: [t.artist, t.album].filter(Boolean).join(" • "),
        thumb: t.thumbnailUrl,
        right: t.durationMs ? fmtTime(t.durationMs) : "",
        href: t.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(t.spotifyId)}` : ""
      }));
    });
  }

  function renderProfileLiked(rec) {
    const panel = makePanel(`Liked Songs (${rec._likedSongs.length} synced of ${rec._stats.likedSongsCount || rec._likedSongs.length})`);
    if (!rec._likedSongs.length) {
      panel.appendChild(makeEmptyInline("No liked songs snapshot synced yet."));
      profileDetailRoot.appendChild(panel);
      return;
    }
    const input = document.createElement("input");
    input.type = "search";
    input.className = "search-input";
    input.placeholder = "Filter liked songs...";
    input.value = innerSearchQuery;

    const list = document.createElement("div");
    list.className = "track-list";
    const paint = () => {
      list.textContent = "";
      const q = innerSearchQuery.trim().toLowerCase();
      const items = q
        ? rec._likedSongs.filter((s) => `${s.title || ""} ${s.artist || ""} ${s.album || ""}`.toLowerCase().includes(q))
        : rec._likedSongs;
      if (!items.length) list.appendChild(makeEmptyInline("No liked songs match your filter."));
      items.forEach((s) => {
        list.appendChild(makeItemRow({
          title: s.title || "Song",
          sub: [s.artist, s.album].filter(Boolean).join(" • "),
          thumb: s.thumbnailUrl,
          right: s.durationMs ? fmtTime(s.durationMs) : (s.likedAtMs ? fmtAgo(s.likedAtMs) : ""),
          href: s.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(s.spotifyId)}` : ""
        }));
      });
    };
    input.addEventListener("input", () => { innerSearchQuery = input.value; paint(); });
    paint();

    panel.append(input, list);
    profileDetailRoot.appendChild(panel);
  }

  function renderProfileHistory(rec) {
    const panel = makePanel(`Listening History (${rec._recentHistory.length} tracks)`);
    if (!rec._recentHistory.length) {
      panel.appendChild(makeEmptyInline("No listening history synced yet."));
      profileDetailRoot.appendChild(panel);
      return;
    }
    const list = document.createElement("div");
    list.className = "track-list";
    rec._recentHistory.forEach((item) => {
      const clock = item.playedAtMs ? new Date(item.playedAtMs).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" }) : "";
      list.appendChild(makeItemRow({
        title: item.title || "Track",
        sub: [item.artist, item.album].filter(Boolean).join(" • "),
        thumb: item.thumbnailUrl,
        right: `${fmtAgo(item.playedAtMs)}${clock ? ` • ${clock}` : ""}`,
        href: item.spotifyId ? `https://open.spotify.com/track/${encodeURIComponent(item.spotifyId)}` : ""
      }));
    });
    panel.appendChild(list);
    profileDetailRoot.appendChild(panel);
  }

  function renderProfileLibrary(rec) {
    const grid = document.createElement("div");
    grid.className = "overview-grid";

    const pArt = makePanel(`Followed Artists (${rec._followedArtists.length})`);
    const artList = document.createElement("div");
    artList.className = "track-list";
    if (!rec._followedArtists.length) {
      artList.appendChild(makeEmptyInline("No followed artists synced."));
    } else {
      rec._followedArtists.forEach((a) => {
        artList.appendChild(makeItemRow({
          title: a.name || "Artist",
          sub: "Followed on Spotify",
          thumb: a.avatarUrl,
          round: true,
          right: a.spotifyId ? "Open ↗" : "",
          href: a.spotifyId ? `https://open.spotify.com/artist/${encodeURIComponent(a.spotifyId)}` : ""
        }));
      });
    }
    pArt.appendChild(artList);

    const pAlb = makePanel(`Saved Albums (${rec._savedAlbums.length})`);
    const albList = document.createElement("div");
    albList.className = "track-list";
    if (!rec._savedAlbums.length) {
      albList.appendChild(makeEmptyInline("No saved albums synced."));
    } else {
      rec._savedAlbums.forEach((a) => {
        albList.appendChild(makeItemRow({
          title: a.title || "Album",
          sub: a.subtitle || "Saved Album",
          thumb: a.thumbnailUrl,
          right: a.spotifyId ? "Open ↗" : "",
          href: a.spotifyId ? `https://open.spotify.com/album/${encodeURIComponent(a.spotifyId)}` : ""
        }));
      });
    }
    pAlb.appendChild(albList);

    grid.append(pArt, pAlb);
    profileDetailRoot.appendChild(grid);
  }

  function makePanel(title, actionLabel = "", onAction = null) {
    const p = document.createElement("section");
    p.className = "panel";
    const head = document.createElement("div");
    head.className = "panel-head";
    const h = document.createElement("h3");
    h.textContent = title;
    head.appendChild(h);
    if (actionLabel && onAction) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "panel-link";
      btn.textContent = actionLabel;
      btn.addEventListener("click", onAction);
      head.appendChild(btn);
    }
    p.appendChild(head);
    return p;
  }

  function makeEmptyInline(msg) {
    const d = document.createElement("div");
    d.className = "empty-inline";
    d.textContent = msg;
    return d;
  }

  // Session Lifecycle
  function enterDashboard() {
    authGate.classList.add("hidden");
    dashboard.classList.remove("hidden");
    mainTabsWrap.classList.remove("hidden");
    refreshBtn.classList.remove("hidden");
    logoutBtn.classList.remove("hidden");

    // Deep-link support: #profile/<uid>
    const m = location.hash.match(/^#profile\/(.+)$/);
    if (m) {
      const uid = decodeURIComponent(m[1]);
      if (listenersMap[uid]) {
        selectedUid = uid;
        setActiveView("detail", false);
      } else {
        setActiveView("live", false);
      }
    } else {
      setActiveView("live", false);
    }
    startRealtime();
  }

  function signOut(errMessage = "") {
    stopRealtime();
    session = null;
    listenersMap = {};
    selectedUid = null;
    sessionStorage.removeItem(SESSION_KEY);
    dashboard.classList.add("hidden");
    mainTabsWrap.classList.add("hidden");
    authGate.classList.remove("hidden");
    connPill.classList.add("hidden");
    refreshBtn.classList.add("hidden");
    logoutBtn.classList.add("hidden");
    showError(errMessage);
  }

  authForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    showError("");
    authSubmit.disabled = true;
    authSubmit.textContent = "Connecting...";

    try {
      const dbUrl = cleanUrl(inputDbUrl ? inputDbUrl.value : DEFAULT_DB_URL);
      let idToken = "";
      let refreshToken = "";
      let expiresAtMs = 0;
      let apiKey = (inputApiKey ? inputApiKey.value : DEFAULT_API_KEY).trim() || DEFAULT_API_KEY;

      if (authMode === "email") {
        const email = (inputEmail.value || "").trim();
        const password = inputPassword.value || "";
        if (!email || !password) throw new Error("Enter your Firebase owner email and password.");

        const auth = await signInWithFirebaseEmail(apiKey, email, password);
        idToken = auth.idToken;
        refreshToken = auth.refreshToken;
        expiresAtMs = auth.expiresAtMs;

        localStorage.setItem(STORAGE_KEY, JSON.stringify({ dbUrl, apiKey, email }));
      } else {
        idToken = (inputToken.value || "").trim();
        localStorage.setItem(STORAGE_KEY, JSON.stringify({ dbUrl, apiKey, email: (inputEmail.value || "").trim() }));
      }

      session = { dbUrl, apiKey, idToken, refreshToken, expiresAtMs };
      await fetchSnapshotOnce();
      sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
      enterDashboard();
    } catch (err) {
      session = null;
      showError(err && err.message ? err.message : "Could not connect to Firebase.");
    } finally {
      authSubmit.disabled = false;
      authSubmit.textContent = "Unlock Live Dashboard";
    }
  });

  if (refreshBtn) {
    refreshBtn.addEventListener("click", () => {
      fetchSnapshotOnce().catch((err) => setConnStatus(err.message || "Refresh failed", true));
    });
  }

  if (logoutBtn) logoutBtn.addEventListener("click", () => signOut(""));

  if (searchInput) searchInput.addEventListener("input", () => renderLiveFeed());
  filterPills.forEach((pill) => {
    pill.addEventListener("click", () => {
      currentFilter = pill.dataset.filter || "all";
      filterPills.forEach((p) => p.classList.toggle("active", p === pill));
      renderLiveFeed();
    });
  });

  if (profilesSearch) profilesSearch.addEventListener("input", () => renderProfilesTab());
  if (profilesSort) profilesSort.addEventListener("change", () => renderProfilesTab());

  // Restore session across reloads
  (async function restoreSession() {
    try {
      const raw = sessionStorage.getItem(SESSION_KEY);
      if (!raw) return;
      const saved = JSON.parse(raw);
      if (!saved || !saved.dbUrl) return;
      session = saved;
      if (session.expiresAtMs && Date.now() > session.expiresAtMs - 120_000) {
        await refreshIdTokenIfPossible();
      }
      await fetchSnapshotOnce();
      enterDashboard();
    } catch (_) {
      sessionStorage.removeItem(SESSION_KEY);
      session = null;
    }
  })();
})();
