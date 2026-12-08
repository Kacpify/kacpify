(() => {
  const DEFAULT_DB_URL = "https://kacpify-live-default-rtdb.europe-west1.firebasedatabase.app";
  const STORAGE_KEY = "kacpify_live_owner_cfg_v1";
  const SESSION_KEY = "kacpify_live_owner_session_v1";
  const LIVE_WINDOW_MS = 120_000; // 2 min freshness window for "Listening Now"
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

  const connPill = document.getElementById("conn-pill");
  const connText = document.getElementById("conn-text");
  const refreshBtn = document.getElementById("refresh-btn");
  const logoutBtn = document.getElementById("logout-btn");
  const lastSyncLabel = document.getElementById("last-sync-label");

  const kpiPlaying = document.getElementById("kpi-playing");
  const kpiRecent = document.getElementById("kpi-recent");
  const kpiTotal = document.getElementById("kpi-total");
  const kpiTopTrack = document.getElementById("kpi-top-track");

  const searchInput = document.getElementById("search-input");
  const filterPills = document.querySelectorAll(".pill");
  const listenersGrid = document.getElementById("listeners-grid");
  const emptyState = document.getElementById("empty-state");

  let authMode = "email";
  let session = null; // { dbUrl, apiKey, idToken, refreshToken, expiresAtMs }
  let listenersMap = {};
  let currentFilter = "all";
  let expandedRecentIds = new Set();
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

  // Load saved non-secret owner config (DB URL, API Key, Email)
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "{}");
    if (saved.dbUrl && inputDbUrl) inputDbUrl.value = saved.dbUrl;
    if (saved.apiKey && inputApiKey) inputApiKey.value = saved.apiKey;
    if (saved.email && inputEmail) inputEmail.value = saved.email;
  } catch (_) {}

  // Auth tab toggle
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

  // Firebase Email/Password Auth via REST Identity Toolkit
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
      throw new Error("Permission denied by Firebase Rules. Check your owner account credentials or Database Rules.");
    }
    if (!res.ok) throw new Error(`Firebase read failed (HTTP ${res.status})`);
    const data = await res.json();
    listenersMap = (data && typeof data === "object") ? data : {};
    if (lastSyncLabel) lastSyncLabel.textContent = `Updated ${new Date().toLocaleTimeString()}`;
    renderDashboard();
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
    renderDashboard();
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

    // Light safety poll + 1s progress ticker for live playing cards
    pollTimer = window.setInterval(() => {
      if (!eventSource || eventSource.readyState !== EventSource.OPEN) {
        fetchSnapshotOnce().catch(() => {});
      }
    }, 12_000);

    tickTimer = window.setInterval(() => {
      updateLiveProgressTicks();
    }, 1_000);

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

  function renderDashboard() {
    const nowMs = Date.now();
    const entries = Object.entries(listenersMap || {})
      .filter(([, v]) => v && typeof v === "object")
      .map(([uid, v]) => ({ uid, ...v }));

    // KPIs
    const liveList = entries.filter((r) => isLiveListener(r, nowMs));
    const activeRecentCount = entries.filter((r) => nowMs - (r.updatedAtMs || 0) <= RECENT_WINDOW_MS).length;
    if (kpiPlaying) kpiPlaying.textContent = String(liveList.length);
    if (kpiRecent) kpiRecent.textContent = String(activeRecentCount);
    if (kpiTotal) kpiTotal.textContent = String(entries.length);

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
    if (kpiTopTrack) kpiTopTrack.textContent = topTrackLabel;

    // Filter + search + sort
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
          r.track && r.track.album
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
      listenersGrid.appendChild(createListenerCard(rec, nowMs));
    });
  }

  function createListenerCard(rec, nowMs) {
    const live = isLiveListener(rec, nowMs);
    const card = document.createElement("article");
    card.className = `listener-card${live ? " is-live" : ""}`;

    // Header
    const head = document.createElement("div");
    head.className = "listener-head";

    const ident = document.createElement("div");
    ident.className = "user-ident";

    const avatarUrl = safeHttpUrl(rec.avatarUrl);
    if (avatarUrl) {
      const img = document.createElement("img");
      img.className = "avatar";
      img.src = avatarUrl;
      img.alt = rec.displayName || "Listener";
      img.loading = "lazy";
      ident.appendChild(img);
    } else {
      const mono = document.createElement("div");
      mono.className = "avatar";
      mono.textContent = ((rec.displayName || "K").trim()[0] || "K").toUpperCase();
      ident.appendChild(mono);
    }

    const nameBox = document.createElement("div");
    nameBox.style.minWidth = "0";
    const nameEl = document.createElement("div");
    nameEl.className = "user-name";
    nameEl.textContent = rec.displayName || rec.uid;
    const subEl = document.createElement("div");
    subEl.className = "user-sub";
    subEl.textContent = `@${rec.uid} • ${fmtAgo(rec.updatedAtMs)}`;
    nameBox.append(nameEl, subEl);
    ident.appendChild(nameBox);

    const badge = document.createElement("span");
    badge.className = `status-badge${live ? " live" : ""}`;
    const dot = document.createElement("span");
    dot.className = "dot";
    const badgeLabel = document.createElement("span");
    badgeLabel.textContent = live
      ? "Listening Now"
      : rec.status === "paused"
        ? "Paused"
        : `Idle • ${fmtAgo(rec.updatedAtMs)}`;
    badge.append(dot, badgeLabel);

    head.append(ident, badge);
    card.appendChild(head);

    // Track Box
    if (rec.track && rec.track.title) {
      const npBox = document.createElement("div");
      npBox.className = "now-playing-box";

      const artUrl = safeHttpUrl(rec.track.thumbnailUrl);
      if (artUrl) {
        const art = document.createElement("img");
        art.className = "cover-art";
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
      card.appendChild(npBox);
    }

    // Footer + Recent Tracks Toggle
    const foot = document.createElement("div");
    foot.className = "card-foot";

    const chips = document.createElement("div");
    chips.className = "chip-row";
    if (rec.appVersion) {
      const c = document.createElement("span");
      c.className = "meta-chip";
      c.textContent = `v${rec.appVersion}`;
      chips.appendChild(c);
    }
    if (rec.deviceLabel) {
      const c = document.createElement("span");
      c.className = "meta-chip";
      c.textContent = rec.deviceLabel;
      chips.appendChild(c);
    }
    foot.appendChild(chips);

    const recents = Array.isArray(rec.recentTracks) ? rec.recentTracks : [];
    if (recents.length > 0) {
      const expanded = expandedRecentIds.has(rec.uid);
      const toggleBtn = document.createElement("button");
      toggleBtn.type = "button";
      toggleBtn.className = "recents-toggle";
      toggleBtn.textContent = expanded ? "Hide Recents" : `Recent (${recents.length})`;
      toggleBtn.addEventListener("click", () => {
        if (expandedRecentIds.has(rec.uid)) expandedRecentIds.delete(rec.uid);
        else expandedRecentIds.add(rec.uid);
        renderDashboard();
      });
      foot.appendChild(toggleBtn);
    }

    card.appendChild(foot);

    if (recents.length > 0 && expandedRecentIds.has(rec.uid)) {
      const list = document.createElement("div");
      list.className = "recents-list";
      recents.slice(0, 10).forEach((item) => {
        const row = document.createElement("div");
        row.className = "recent-item";

        const thumbUrl = safeHttpUrl(item.thumbnailUrl);
        if (thumbUrl) {
          const t = document.createElement("img");
          t.className = "recent-thumb";
          t.src = thumbUrl;
          t.alt = item.title || "";
          t.loading = "lazy";
          row.appendChild(t);
        }

        const info = document.createElement("div");
        info.className = "recent-info";
        const tTitle = document.createElement("div");
        tTitle.className = "recent-title";
        tTitle.textContent = item.title || "Unknown";
        const tArtist = document.createElement("div");
        tArtist.className = "recent-artist";
        tArtist.textContent = item.artist || "";
        info.append(tTitle, tArtist);

        const age = document.createElement("span");
        age.className = "recent-age";
        age.textContent = fmtAgo(item.playedAtMs);

        row.append(info, age);
        list.appendChild(row);
      });
      card.appendChild(list);
    }

    return card;
  }

  function enterDashboard() {
    authGate.classList.add("hidden");
    dashboard.classList.remove("hidden");
    refreshBtn.classList.remove("hidden");
    logoutBtn.classList.remove("hidden");
    startRealtime();
  }

  function signOut(errMessage = "") {
    stopRealtime();
    session = null;
    listenersMap = {};
    sessionStorage.removeItem(SESSION_KEY);
    dashboard.classList.add("hidden");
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
      const dbUrl = cleanUrl(inputDbUrl.value);
      let idToken = "";
      let refreshToken = "";
      let expiresAtMs = 0;
      let apiKey = "";

      if (authMode === "email") {
        apiKey = (inputApiKey.value || "").trim();
        const email = (inputEmail.value || "").trim();
        const password = inputPassword.value || "";
        if (!apiKey) throw new Error("Enter your Firebase Web API Key (click </> Web icon in Firebase Project Settings if you don't see it yet).");
        if (!email || !password) throw new Error("Enter your Firebase owner email and password.");

        const auth = await signInWithFirebaseEmail(apiKey, email, password);
        idToken = auth.idToken;
        refreshToken = auth.refreshToken;
        expiresAtMs = auth.expiresAtMs;

        localStorage.setItem(STORAGE_KEY, JSON.stringify({ dbUrl, apiKey, email }));
      } else {
        idToken = (inputToken.value || "").trim();
        localStorage.setItem(STORAGE_KEY, JSON.stringify({
          dbUrl,
          apiKey: (inputApiKey.value || "").trim(),
          email: (inputEmail.value || "").trim()
        }));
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

  refreshBtn.addEventListener("click", () => {
    fetchSnapshotOnce().catch((err) => setConnStatus(err.message || "Refresh failed", true));
  });

  logoutBtn.addEventListener("click", () => signOut(""));

  searchInput.addEventListener("input", () => renderDashboard());
  filterPills.forEach((pill) => {
    pill.addEventListener("click", () => {
      currentFilter = pill.dataset.filter || "all";
      filterPills.forEach((p) => p.classList.toggle("active", p === pill));
      renderDashboard();
    });
  });

  // Restore active browser-tab session automatically on reload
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
