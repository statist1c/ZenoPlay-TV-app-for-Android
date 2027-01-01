(() => {
    if (location.href !== __PAGE__) return false;
    const frame = Array.from(document.querySelectorAll('iframe')).find(f => f.src === __EMBED__);
    if (!frame) {
        const buttons = Array.from(document.querySelectorAll('button'));
        const find = label => buttons.find(b => b.textContent.trim().replace(/\s+/g,' ') === label);
        const tab = find('Плеър __NUMBER__') || find('Гледай онлайн');
        if (tab && !tab.disabled && Date.now() - Number(tab.dataset.zenoSelected || 0) > 1500) {
            tab.dataset.zenoSelected = String(Date.now());
            tab.click();
        }
        return false;
    }
    // Leave the original iframe mounted so the page keeps its own playback session.
    const style = document.createElement('style');
    frame.setAttribute('data-zeno-screen','');
    for (let p = frame.parentElement; p; p = p.parentElement) p.setAttribute('data-zeno-parent','');
    style.textContent = '[data-zeno-parent]{transform:none!important;contain:none!important;filter:none!important;overflow:visible!important;clip-path:none!important}' +
        'html,body{margin:0!important;overflow:hidden!important;background:black!important}' +
        '[data-zeno-parent]>:not([data-zeno-parent]):not([data-zeno-screen]){display:none!important}' +
        'iframe[data-zeno-screen]{position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;border:none!important;z-index:2147483647!important}';
    document.head.appendChild(style);
    return true;
})()
