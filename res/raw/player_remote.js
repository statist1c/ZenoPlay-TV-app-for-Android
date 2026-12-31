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

    // The provider owns the resume decision. Only a viewer's OK activates it.
    function bindResumePrompt() {
        if (!window.zenoResumePrompt || window === window.top) return;
        const bridge = window.zenoResumePrompt;
        let choices = [], index = 0;
        const css = document.createElement('style');
        css.textContent = '[data-zeno-choice]{outline:5px solid #00ffe1!important;outline-offset:4px!important;box-shadow:0 0 0 4px #001825!important}';
        function findChoices() {
            const visible = b => b && !b.disabled && b.getClientRects().length &&
                getComputedStyle(b).visibility === 'visible';
            for (const actions of document.querySelectorAll('.jw8-resume__actions')) {
                const primary = actions.querySelector('button.jw8-resume__button--primary');
                const restart = actions.querySelector('button.jw8-resume__button--ghost');
                if (visible(primary) && visible(restart)) return [primary,restart];
            }
            const buttons = Array.from(document.querySelectorAll('button,[role="button"]'));
            const find = text => buttons.find(b => b.textContent.trim().toLowerCase() === text &&
                visible(b));
            const left = find('continue'), right = find('start over');
            if (!left || !right) return [];
            for (let p = left.parentElement; p && p !== document.body; p = p.parentElement) {
                if (p.contains(right) && /continue\s+watching\?/i.test(p.textContent)) return [left,right];
            }
            return [];
        }
        function highlight() {
            if (!css.isConnected) document.head.appendChild(css);
            choices.forEach((b,i) => b.toggleAttribute('data-zeno-choice', i === index));
        }
        function update() {
            const next = findChoices();
            if (choices[0] === next[0] && choices[1] === next[1]) return;
            choices.forEach(b => b.removeAttribute('data-zeno-choice'));
            choices = next;
            index = 0;
            if (choices.length) highlight();
            bridge.postMessage(choices.length ? 'open' : 'closed');
        }
        bridge.onmessage = ({data}) => {
            const previous = choices;
            update();
            if (!choices.length || previous !== choices) return;
            if (data === 'ok') {
                resumeAt = 0;
                choices[index].click();
                update();
            } else if (data === 'left' || data === 'right') {
                index = data === 'right' ? 1 : 0;
                highlight();
            }
        };
        window.setInterval(update, 350);
        window.addEventListener('pagehide', () => bridge.postMessage('closed'));
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', bindResumePrompt, {once:true});
    } else bindResumePrompt();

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
        // Leave Byse confirmation to the viewer's remote.
        if (window.location && window.location.hostname === 'bysekoze.com') return;
        const button = document.querySelector('.jw-display-icon-container .jw-icon-display, ' +
            '.vjs-big-play-button, .plyr__control--overlaid, button[aria-label="Play" i]');
        if (button && !attemptedButton && button.getClientRects().length &&
            (!v || !v.currentSrc || v.readyState >= 2)) {
            attemptedButton = button;
            button.click();
        }
    }
    let waitingAt=0, waiting=0, buffers=0;
    function reportProgress(event) {
        const v = event.target;
        if (!(v instanceof HTMLVideoElement) || !Number.isFinite(v.duration) ||
            v.duration < 60 || !v.getBoundingClientRect().width || v !== video()) return;
        if (event.type === 'waiting' && !v.seeking && !v.paused && v.currentTime > 2 && !waitingAt) waitingAt=Date.now();
        if (waitingAt && ['playing','pause','seeking','ended'].includes(event.type)) {
            if (event.type === 'playing') {
                const delay=Date.now()-waitingAt;
                if(delay>500){waiting+=delay;buffers++;}
            }
            waitingAt=0;
        }
        if (['seeking','pause','ended','ratechange','waiting','playing'].includes(event.type)) {
            window.top.postMessage({channel,motion:event.type,rate:v.playbackRate},'*');
        }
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
            height:v.videoHeight,buffers,waiting,watchedMs: Math.floor(watchedMs), rate: v.playbackRate || 1, frame
        }}, '*');
    }
    if (window !== window.top) {
        for (const type of ['loadedmetadata', 'canplay', 'playing', 'timeupdate','waiting','ratechange','seeking', 'seeked', 'pause', 'ended']) {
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

    let subtitleTrack;
    let subtitleVideo;
    let subtitleTimer;
    const previousTracks = new Set();
    let providerCaptionStyle;
    const captionLayers = '.jw-captions, .jw-subs, .vjs-text-track-display, .plyr__captions, ' +
        '.shaka-text-container, .art-subtitle, .dplayer-subtitle, .mejs__captions-layer, ' +
        '.media-captions, media-captions, [data-media-captions]';
    const externalTracks = new WeakMap();

    function reportSubtitle() {
        if (!subtitleTrack || !subtitleTrack.activeCues) return;
        const text = Array.from(subtitleTrack.activeCues)
            .map(cue => cue.getCueAsHTML().textContent)
            .join('\n').slice(0, 1000);
        window.top.postMessage({channel, subtitle: text}, '*');
    }

    function removeSubtitleTrack() {
        if (subtitleTrack) {
            subtitleTrack.removeEventListener('cuechange', reportSubtitle);
            subtitleTrack.mode = 'hidden';
            while (subtitleTrack.cues && subtitleTrack.cues.length) {
                subtitleTrack.removeCue(subtitleTrack.cues[0]);
            }
            subtitleTrack.mode = 'disabled';
        }
        for (const track of previousTracks) track.mode = 'showing';
        previousTracks.clear();
        if (providerCaptionStyle) providerCaptionStyle.remove();
        providerCaptionStyle = undefined;
        subtitleTrack = undefined;
        subtitleVideo = undefined;
    }

    function suppressProviderCaptions(remember) {
        for (const track of Array.from(subtitleVideo.textTracks)) {
            if (track !== subtitleTrack && track.mode === 'showing'
                    && (track.kind === 'subtitles' || track.kind === 'captions')) {
                if (remember) previousTracks.add(track);
                track.mode = 'disabled';
            }
        }
        if (!providerCaptionStyle || !providerCaptionStyle.isConnected) {
            providerCaptionStyle = document.createElement('style');
            providerCaptionStyle.textContent = captionLayers + '{visibility:hidden!important}' +
                'video::cue{color:transparent!important;background-color:transparent!important;text-shadow:none!important}';
            (document.head || document.documentElement).appendChild(providerCaptionStyle);
        }
    }

    function setSubtitles(vtt, offset) {
        window.clearInterval(subtitleTimer);
        removeSubtitleTrack();
        if (!vtt || window === window.top || typeof VTTCue !== 'function') return;
        const toSeconds = stamp => stamp.split(':').reduce((seconds, part) => seconds * 60 + Number(part), 0);
        const cues = [];
        for (const block of vtt.replace(/\r\n?/g, '\n').split(/\n[ \t]*\n/)) {
            const timing = /^(\d{2,}:\d{2}(?::\d{2})?\.\d{3})[ \t]+-->[ \t]+(\d{2,}:\d{2}(?::\d{2})?\.\d{3})[^\n]*\n([\s\S]+)$/m.exec(block);
            if (!timing) continue;
            const start = toSeconds(timing[1]);
            const end = toSeconds(timing[2]);
            if (end > start) cues.push([start, end, timing[3]]);
        }
        if (!cues.length) return;
        function attach() {
            const v = video();
            if (!v) {
                if (subtitleVideo) {
                    removeSubtitleTrack();
                    window.top.postMessage({channel, subtitle: ''}, '*');
                }
                return;
            }
            if (subtitleVideo === v) {
                suppressProviderCaptions();
                return;
            }
            removeSubtitleTrack();
            subtitleVideo = v;
            subtitleTrack = externalTracks.get(v);
            if (!subtitleTrack) {
                subtitleTrack = v.addTextTrack('subtitles', 'Български (ZenoPlay)', 'bg');
                externalTracks.set(v, subtitleTrack);
            }
            subtitleTrack.mode = 'hidden';
            for (const [start, end, text] of cues) subtitleTrack.addCue(new VTTCue(Math.max(0,start+offset),Math.max(0.01,end+offset),text));
            subtitleTrack.addEventListener('cuechange', reportSubtitle);
            suppressProviderCaptions(true);
            reportSubtitle();
        }
        attach();
        subtitleTimer = window.setInterval(attach, 500);
    }

    window.addEventListener('message', event => {
        const data = event.data;
        if (!data || data.channel !== channel ||
            (event.source !== window.parent && event.source !== window)) return;
        if (['languages','language','jump'].includes(data.command)) {
            const v=video();
            if(v && v.duration>=60 && v.getBoundingClientRect().width) {
                if(data.command==='jump' && v.seekable.length && data.target>0 && data.target<v.duration &&
                        Math.abs(data.duration-v.duration)<2) v.currentTime=data.target;
                if(v.audioTracks && data.command==='languages') {
                    const list=Array.from(v.audioTracks).map(a=>a.language||'').slice(0,20);
                    if(list.length)window.top.postMessage({channel,languages:list,frame},'*');
                }
                if(data.command==='language' && data.frame===frame && v.audioTracks && v.audioTracks[data.index])
                    v.audioTracks[data.index].enabled=true;
            }
            for(let i=0;i<window.frames.length;i++)window.frames[i].postMessage(data,'*');
            return;
        }
        if (data.command === 'subtitles') {
            if (typeof data.vtt !== 'string' || data.vtt.length > 512 * 1024) return;
            if (window === window.top) window.zenoSubtitle = '';
            setSubtitles(data.vtt,Math.max(-120,Math.min(120,Number(data.offset)||0)));
            for (let i = 0; i < window.frames.length; i++) window.frames[i].postMessage(data, '*');
            return;
        }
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
        window.zenoSubtitle = '';
        window.zenoMediaDone = 0;
        window.zenoQuality = null;
        window.addEventListener('message', event => {
            if (!event.data || event.data.channel !== channel) return;
            if (event.data.languages) window.zenoLanguages={frame:event.data.frame,list:event.data.languages};
            if (event.data.motion) {
                if(event.data.motion!=='ratechange')window.zenoPaused=event.data.motion!=='playing';
                window.zenoSpeed=event.data.rate;
            }
            if (typeof event.data.subtitle === 'string') window.zenoSubtitle = event.data.subtitle;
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
