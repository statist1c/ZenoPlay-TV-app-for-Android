(() => {
    const channel = '__CHANNEL__';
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
            if (Number.isInteger(event.data.done)) {
                window.zenoMediaDone = Math.max(window.zenoMediaDone, event.data.done);
            }
        });
    }
})();
