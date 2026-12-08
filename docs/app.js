(() => {
  const OWNER = "Kacpify";
  const REPO = "kacpify";
  const RELEASE_API = `https://api.github.com/repos/${OWNER}/${REPO}/releases/latest`;
  const FALLBACK_URL = `https://github.com/${OWNER}/${REPO}/releases/latest`;

  // 1. Scroll-reveal choreography
  const revealEls = document.querySelectorAll(".reveal");
  if ("IntersectionObserver" in window) {
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add("is-visible");
            observer.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.12 }
    );
    revealEls.forEach((el) => observer.observe(el));
  } else {
    revealEls.forEach((el) => el.classList.add("is-visible"));
  }

  // 2. Subtle cursor-tracked specular glass rim (rAF throttled)
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (!reduceMotion) {
    document.querySelectorAll(".glass-reactive").forEach((el) => {
      let rafId = 0;
      el.addEventListener("pointermove", (e) => {
        if (rafId) return;
        rafId = requestAnimationFrame(() => {
          const rect = el.getBoundingClientRect();
          const x = ((e.clientX - rect.left) / rect.width) * 100;
          const y = ((e.clientY - rect.top) / rect.height) * 100;
          el.style.setProperty("--mx", `${x.toFixed(1)}%`);
          el.style.setProperty("--my", `${y.toFixed(1)}%`);
          rafId = 0;
        });
      });
    });
  }

  // 3. Interactive Kacpify 2.0 accent color preview
  const swatches = document.querySelectorAll(".accent-swatch");
  swatches.forEach((btn) => {
    const hex = btn.getAttribute("data-accent");
    if (hex) btn.style.background = hex;
    btn.addEventListener("click", () => {
      const rgb = btn.getAttribute("data-rgb");
      if (hex) document.documentElement.style.setProperty("--accent", hex);
      if (rgb) document.documentElement.style.setProperty("--accent-rgb", rgb);
      swatches.forEach((s) => s.classList.toggle("active", s === btn));
    });
  });

  // 4. Interactive Spotify <-> Kacpify two-way sync heart preview
  const likeBtn = document.getElementById("demo-like-btn");
  const syncChip = document.getElementById("sync-chip");
  const syncChipText = document.getElementById("sync-chip-text");
  let isLiked = true;
  let syncTimer = 0;

  if (likeBtn && syncChip && syncChipText) {
    likeBtn.addEventListener("click", () => {
      isLiked = !isLiked;
      likeBtn.classList.toggle("liked", isLiked);
      syncChip.classList.add("flash");
      syncChipText.textContent = isLiked ? "Liked on Spotify" : "Removed on Spotify";
      clearTimeout(syncTimer);
      syncTimer = window.setTimeout(() => {
        syncChip.classList.remove("flash");
        syncChipText.textContent = "Spotify Native";
      }, 1500);
    });
  }

  // 5. Autofocus synced lyrics preview loop
  const lyricsTrack = document.getElementById("demo-lyrics-track");
  const progressBar = document.getElementById("demo-progress");
  const elapsedLabel = document.getElementById("demo-elapsed");

  if (lyricsTrack && !reduceMotion) {
    const lines = Array.from(lyricsTrack.querySelectorAll(".lyric-line"));
    const timestamps = ["1:10", "1:14", "1:19", "1:24", "1:29"];
    const widths = [28, 36, 44, 52, 60];
    let idx = 1;

    window.setInterval(() => {
      idx = (idx + 1) % lines.length;
      lines.forEach((line, i) => line.classList.toggle("active", i === idx));
      const offsetPx = Math.max(0, idx * 26 - 10);
      lyricsTrack.style.transform = `translateY(-${offsetPx}px)`;
      if (progressBar) progressBar.style.width = `${widths[idx]}%`;
      if (elapsedLabel) elapsedLabel.textContent = timestamps[idx];
    }, 2600);
  }

  // 6. Fetch latest GitHub Release dynamically for 1-click APK download
  const formatSize = (bytes) => {
    if (!bytes || bytes <= 0) return "";
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  };

  async function hydrateLatestRelease() {
    const versionPill = document.getElementById("version-pill");
    const downloadBtn = document.getElementById("download-btn");
    const downloadMeta = document.getElementById("download-meta");
    const releaseTitle = document.getElementById("release-title");
    const releaseDate = document.getElementById("release-date");
    const releaseNotes = document.getElementById("release-notes");
    const releaseDownloadBtn = document.getElementById("release-download-btn");

    try {
      const res = await fetch(RELEASE_API, {
        headers: { Accept: "application/vnd.github+json" }
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();

      const tag = data.tag_name || "v2.0.0";
      const assets = Array.isArray(data.assets) ? data.assets : [];
      const releaseApk =
        assets.find((a) => /release.*\.apk$/i.test(a.name || "")) ||
        assets.find((a) => /\.apk$/i.test(a.name || ""));

      const apkUrl = (releaseApk && releaseApk.browser_download_url) || data.html_url || FALLBACK_URL;
      const sizeStr = releaseApk ? formatSize(releaseApk.size) : "";

      if (versionPill) {
        versionPill.textContent = `Kacpify ${tag} • Android 8.0+${sizeStr ? ` • ${sizeStr}` : ""}`;
      }
      if (downloadBtn) downloadBtn.href = apkUrl;
      if (downloadMeta) downloadMeta.textContent = tag;
      if (releaseTitle) releaseTitle.textContent = data.name || `Kacpify ${tag}`;
      if (releaseDate && data.published_at) {
        const dt = new Date(data.published_at);
        releaseDate.textContent = `Published ${dt.toLocaleDateString(undefined, {
          year: "numeric",
          month: "short",
          day: "numeric"
        })}${sizeStr ? ` • ${sizeStr}` : ""}`;
      }
      if (releaseNotes) {
        releaseNotes.textContent = (data.body && data.body.trim()) ||
          "100% Spotify-native sync, 5-band Audio DSP studio, 52+ features, 34+ UI customizations, and permanently signed in-app updates.";
      }
      if (releaseDownloadBtn) {
        releaseDownloadBtn.href = apkUrl;
        releaseDownloadBtn.textContent = `Download ${tag} APK`;
      }
    } catch (_) {
      if (releaseNotes) {
        releaseNotes.textContent =
          "Download the latest permanently signed Kacpify 2.0 APK directly from GitHub Releases. Kacpify checks for future updates automatically inside the app.";
      }
    }
  }

  hydrateLatestRelease();
})();
