(() => {
    const channel = '__CHANNEL__';
    let resumeAt = __RESUME_AT__;
    const resumeDuration = __RESUME_DURATION__;
    let lastReport = 0;
    let watchedMs = 0;
    let sampledVideo;
    let sampledAt = 0;
    let sampledPosition = 0;
    let sampledPlaying = false;
    let watchedVideo;
    let lastPosition = 0;
    let lastAdvance = 0;
    let sawPlayback = false;
    let reportedStall = false;

    function watchPlayback() {
        const v = video();
        const now = Date.now();
        if (v !== watchedVideo) {
            watchedVideo = v;
            lastPosition = v ? v.currentTime : 0;
            lastAdvance = now;
            sawPlayback = false;
            reportedStall = false;
            return;
        }
        if (!v || !Number.isFinite(v.duration) || v.duration < 60) return;
        if (v.currentTime !== lastPosition) {
            lastPosition = v.currentTime;
            lastAdvance = now;
            if (!v.paused && !v.seeking && v.currentTime > 2) sawPlayback = true;
        }
        if (document.hidden || v.seeking || v.ended || v.duration - v.currentTime <= 20 ||
            (v.paused && !v.error)) {
            lastAdvance = now;
            return;
        }
        if (sawPlayback && !reportedStall && now - lastAdvance >= 20000) {
            reportedStall = true;
            window.top.postMessage({channel, progress: {
                position: Math.floor(v.currentTime), duration: Math.floor(v.duration), stalled: true
            }}, '*');
        }
    }
    let autoplayPending = window !== window.top;
    let autoplayTimer;
    let attemptedVideo;
    let attemptedButton;
    const autoplayDeadline = Date.now() + 18000;

    function stopAutoplay() {
        autoplayPending = false;
        window.clearInterval(autoplayTimer);
    }

    function tryAutoplay() {
        if (!autoplayPending) return;
        if (Date.now() >= autoplayDeadline) {
            stopAutoplay();
            return;
        }
        const v = video();
        if (v && !v.paused && !v.ended) {
            stopAutoplay();
            return;
        }
        if (v && v.currentSrc && attemptedVideo !== v) {
            attemptedVideo = v;
            v.play().then(stopAutoplay, () => {});
            return;
        }
        const button = document.querySelector('.jw-display-icon-container .jw-icon-display, ' +
            '.vjs-big-play-button, .plyr__control--overlaid, button[aria-label="Play" i]');
        if (button && !attemptedButton && button.getClientRects().length &&
            (!v || !v.currentSrc || v.readyState >= 2)) {
            attemptedButton = button;
            button.click();
        }
    }
    function reportProgress(event) {
        const v = event.target;
        if (!(v instanceof HTMLVideoElement) || !Number.isFinite(v.duration) ||
            v.duration < 60 || !v.getBoundingClientRect().width || v !== video()) return;
        if (resumeAt !== 0) {
            if (Math.abs(v.duration - resumeDuration) > Math.max(120, resumeDuration * 0.1)) return;
            if (!v.seekable.length) return;
            if (resumeAt === -1) {
                v.currentTime = v.seekable.start(0);
                resumeAt = 0;
            }
            for (let i = 0; resumeAt > 0 && i < v.seekable.length; i++) {
                if (resumeAt >= v.seekable.start(i) && resumeAt < v.seekable.end(i) && resumeAt < v.duration - 10) {
                    v.currentTime = resumeAt;
                    resumeAt = 0;
                    break;
                }
            }
            if (resumeAt > 0) return;
        }
        const now = Date.now();
        const advancing = !document.hidden && !v.paused && !v.seeking && !v.ended;
        const elapsed = now - sampledAt;
        const mediaMs = (v.currentTime - sampledPosition) * 1000 / Math.max(0.1, v.playbackRate || 1);
        if (sampledVideo === v && sampledPlaying && !document.hidden && !v.seeking &&
            event.type !== 'seeked' && elapsed > 0 && elapsed <= 5000 && mediaMs > 0 && mediaMs <= elapsed + 400) {
            watchedMs += Math.min(elapsed, mediaMs);
        }
        sampledVideo = v;
        sampledAt = now;
        sampledPosition = v.currentTime;
        sampledPlaying = advancing;
        if (event.type === 'timeupdate' && now - lastReport < 2000) return;
        lastReport = now;
        window.top.postMessage({channel, progress: {
            position: Math.floor(v.currentTime), duration: Math.floor(v.duration), ended: v.ended,
            watchedMs: Math.floor(watchedMs), rate: v.playbackRate || 1, frame
        }}, '*');
    }
    if (window !== window.top) {
        for (const type of ['loadedmetadata', 'canplay', 'playing', 'timeupdate', 'seeked', 'pause', 'ended']) {
            document.addEventListener(type, reportProgress, true);
        }
        for (const type of ['loadedmetadata', 'canplay', 'playing']) {
            document.addEventListener(type, tryAutoplay, true);
        }
        autoplayTimer = window.setInterval(tryAutoplay, 500);
        window.setInterval(watchPlayback, 4000);
    }
    const frame = Math.random().toString(36).slice(2);
    function jwQuality() {
        if (typeof window.jwplayer !== 'function') return null;
        try {
            const player = window.jwplayer();
            const levels = player.getQualityLevels();
            if (!Array.isArray(levels) || !levels.length) return null;
            return {player, levels};
        } catch (_) {
            return null;
        }
    }

    function openProviderQuality() {
        const button = document.querySelector(
            '.jw-settings-quality, .vjs-quality-selector button, button[data-plyr="settings"], ' +
            'button[aria-label="Quality" i], button[title="Quality" i]');
        if (!button || !button.getClientRects().length) return false;
        if (button.getAttribute('aria-expanded') !== 'true' && button.getAttribute('aria-pressed') !== 'true') {
            button.click();
        }
        const quality = document.querySelector('.plyr__menu__container button[data-plyr="quality"]');
        if (quality && quality.getClientRects().length) quality.click();
        return true;
    }

    function video() {
        const candidates = Array.from(document.querySelectorAll('video'));
        return candidates.filter(v => v.getBoundingClientRect().width > 0)
            .sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0];
    }
    window.addEventListener('message', event => {
        const data = event.data;
        if (!data || data.channel !== channel ||
            (event.source !== window.parent && event.source !== window)) return;
        lastAdvance = Date.now();
        if (data.command === 'play' || data.command === 'toggle' ||
            data.command === 'pause' || data.command === 'stop') stopAutoplay();
        if (data.command === 'quality' || data.command === 'setQuality') {
            const quality = jwQuality();
            if (data.command === 'setQuality' && data.frame === frame && quality &&
                Number.isInteger(data.index) && data.index >= 0 && data.index < quality.levels.length) {
                quality.player.setCurrentQuality(data.index);
                window.top.postMessage({channel, done: data.id}, '*');
                return;
            }
            if (data.command === 'quality' && quality) {
                const levels = quality.levels.map(level => String(level.label || (level.height ? level.height + 'p' : '')).slice(0, 40));
                window.top.postMessage({channel, quality: {id: data.id, frame, levels,
                    selected: quality.player.getCurrentQuality()}}, '*');
                return;
            }
            if (data.command === 'quality' && openProviderQuality()) {
                window.top.postMessage({channel, quality: {id: data.id, providerMenu: true}}, '*');
                return;
            }
            for (let i = 0; i < window.frames.length; i++) window.frames[i].postMessage(data, '*');
            return;
        }
        const v = video();
        if (!v) {
            for (let i = 0; i < window.frames.length; i++) window.frames[i].postMessage(data, '*');
            return;
        }
        let handled = true;
        const acknowledge = () => window.top.postMessage({channel, done: data.id}, '*');
        switch (data.command) {
            case 'play':
            case 'toggle':
                if (v.paused) {
                    if (!v.currentSrc) return;
                    v.play().then(acknowledge, () => {});
                    return;
                }
                if (data.command === 'toggle') v.pause();
                break;
            case 'pause': v.pause(); break;
            case 'stop':
                v.pause();
                if (Number.isFinite(v.duration)) v.currentTime = 0;
                break;
            case 'rewind':
            case 'forward':
                if (!v.seekable.length) return;
                const lower = v.seekable.start(0);
                const upper = v.seekable.end(v.seekable.length - 1);
                v.currentTime = Math.max(lower, Math.min(upper,
                    v.currentTime + (data.command === 'forward' ? 10 : -10)));
                break;
            default: handled = false;
        }
        if (handled) acknowledge();
    });
    if (window === window.top) {
        window.zenoMediaDone = 0;
        window.zenoQuality = null;
        window.addEventListener('message', event => {
            if (!event.data || event.data.channel !== channel) return;
            if (event.data.quality) window.zenoQuality = event.data.quality;
            if (event.data.progress && window.zenoProgress) {
                window.zenoProgress.postMessage(JSON.stringify(event.data.progress));
            }
            if (Number.isInteger(event.data.done)) {
                window.zenoMediaDone = Math.max(window.zenoMediaDone, event.data.done);
            }
        });
    }
})();
