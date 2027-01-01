// No network. A parent wrapper and an embedded video with a synthetic clock.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const script=fs.readFileSync('res/raw/player_remote.js','utf8').replace('__RESUME_AT__','0').replace('__RESUME_DURATION__','0');
const channel='__CHANNEL__', progress=[],events={},native={mode:'showing',kind:'captions'};
const cues=[],track={cues,addCue:c=>cues.push(c),removeCue:()=>cues.shift(),addEventListener(){},removeEventListener(){}};
class HTMLVideoElement{}
class VTTCue {constructor(start,end,text){Object.assign(this,{start,end,text});}}
const video=Object.assign(new HTMLVideoElement(),{
    currentTime:10,duration:600,videoHeight:1080,playbackRate:1,seekable:{length:1},
    getBoundingClientRect:()=>({width:1920}),textTracks:[native],audioTracks:[{language:'bg'}],addTextTrack:()=>track
});
const document={querySelectorAll:()=>[video],createElement:()=>({remove(){}}),head:{appendChild(){}},
    addEventListener:(type,fn)=>(events[type]??=[]).push(fn)};
let now=5000;
function frame(parent){
    const hooks=[],window={frames:[],setInterval(){},clearInterval(){},
        addEventListener:(type,fn)=>hooks.push(fn),postMessage:data=>hooks.forEach(fn=>fn({data,source:window.parent}))};
    window.top=window.parent=parent||window;
    if(parent)parent.frames.push(window);
    vm.runInNewContext(script,{window,document,VTTCue,HTMLVideoElement,Date:{now:()=>now}});
    return window;
}
const top=frame(),child=frame(top);
top.zenoProgress={postMessage:s=>progress.push(JSON.parse(s))};
function send(command,props={}){top.postMessage({channel,command,...props});}
function fire(type){events[type].forEach(fn=>fn({type,target:video}));}
fire('playing');now+=3000;video.currentTime+=3;fire('timeupdate');
fire('waiting');now+=1100;fire('playing');now+=4000;video.currentTime+=4;fire('timeupdate');
assert.ok(progress.some(p=>p.height===1080 && p.buffers===1 && p.waiting===1100));
fire('pause');fire('ratechange');assert.equal(top.zenoPaused,true);
fire('playing');assert.equal(top.zenoPaused,false);
fire('seeking');assert.equal(top.zenoPaused,true);
send('subtitles',{vtt:'WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nТест',offset:0.5});
assert.equal(cues[0].start,1.5);assert.equal(native.mode,'disabled');
send('subtitles',{vtt:''});assert.equal(cues.length,0);assert.equal(native.mode,'showing');
send('languages');assert.equal(top.zenoLanguages.list[0],'bg');
send('language',{index:0,frame:top.zenoLanguages.frame});assert.equal(video.audioTracks[0].enabled,true);
send('jump',{duration:300,target:90});assert.notEqual(video.currentTime,90);
send('jump',{duration:600,target:90});assert.equal(video.currentTime,90);
console.log('Frame, progress, buffering, pause, seek, subtitle and language checks passed');

// Byse resume dialog appears late, then releases the remote after either choice.
for (const named of [false,true]) for (const restart of [false,true]) {
    const signals=[], timers=[], clicks=[];
    const bridge={postMessage:s=>signals.push(s)};
    const win={top:{},zenoResumePrompt:bridge,addEventListener(){},setInterval(fn,ms){timers.push([ms,fn]);}};
    const dialog={contains:b=>buttons.includes(b),textContent:'Continue watching? You stopped at 29:59.'};
    let visible=false;
    const buttons=['Continue','Start over'].map(textContent=>({
        textContent,parentElement:dialog,getClientRects:()=>visible?[{}]:[],
        toggleAttribute(k,v){this.marked=v;}, removeAttribute(){this.marked=false;},
        click(){clicks.push(textContent);visible=false;}
    }));
    const actions={querySelector:s=>buttons[s.endsWith('--primary')?0:1]};
    const doc={...document,querySelectorAll:s=>s==='.jw8-resume__actions' ? (named?[actions]:[]) : (named?[]:buttons)};
    vm.runInNewContext(script,{window:win,document:doc,getComputedStyle:()=>({visibility:'visible'})});
    const tick=timers.find(([ms])=>ms===350)[1];
    const press=data=>bridge.onmessage({data});
    tick();
    assert.deepEqual(signals,[]);
    visible=true;
    tick();
    assert.ok(buttons[0].marked);
    press('right');
    assert.ok(buttons[1].marked && !buttons[0].marked);
    if(!restart) press('left');
    assert.equal(clicks.length,0);
    press('ok');press('ok');
    assert.deepEqual(clicks,[restart?'Start over':'Continue']);
    assert.deepEqual(signals,['open','closed']);
}
console.log('Byse resume navigation passed');
