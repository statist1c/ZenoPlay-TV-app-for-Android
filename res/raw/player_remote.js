(() => {
    const channel = '__CHANNEL__';
    function video() {
        const candidates = Array.from(document.querySelectorAll('video'));
        return candidates.filter(v => v.getBoundingClientRect().width > 0)
            .sort((a, b) => b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight)[0];
    }
    window.addEventListener('message', event => {
        const data = event.data;
        if (!data || data.channel !== channel ||
            (event.source !== window.parent && event.source !== window)) return;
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
        window.addEventListener('message', event => {
            if (event.data && event.data.channel === channel && Number.isInteger(event.data.done)) {
                window.zenoMediaDone = Math.max(window.zenoMediaDone, event.data.done);
            }
        });
    }
})();
