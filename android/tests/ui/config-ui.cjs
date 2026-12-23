const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { JSDOM } = require("jsdom");
const html = fs.readFileSync(path.join(__dirname, "../../app/src/main/assets/web/index.html"), "utf8");
const sleep = n => new Promise(resolve => setTimeout(resolve, n));

async function until(test, name) {
  for (let n=0;n<180;n++){if(test())return; await sleep(20)}
  throw Error("Timeout: "+name)
}
async function run(tv) {
  const calls=[];
  const state={ok:true,ready:true,huePaired:true,tvPaired:true,areaId:"test-area",areaName:"Test",bridgeIp:"192.0.2.1",
    sofaType:"straight",activeProfile:"film",source:"auto",mode:"ambilight",smoothingMs:300,brightness:1,saturation:1,stripMode:"fast",hasGradient:true,
    tvWidthCm:122,status:"SYNCING",fps:25,restRate:0,version:"test"};
  const profiles={film:{brightness:1,saturation:1,smoothingMs:300,source:"auto"},game:{brightness:1,saturation:1,smoothingMs:60,source:"auto"}};
  const profileReply=()=>({ok:true,active:state.activeProfile,version:1,profiles:structuredClone(profiles)});
  const channels=[
    {channelId:2,name:"Play left",bindingTag:"a".repeat(64),hueX:-1,hueZ:0,x:-1,z:0,overridden:false,editable:true,intensity:1,reactivity:1,calibrationOverridden:false},
    {channelId:3,name:"Play right",bindingTag:"b".repeat(64),hueX:1,hueZ:0,x:1,z:0,overridden:false,editable:true,intensity:1,reactivity:1,calibrationOverridden:false},
    {channelId:4,name:"Gradient strip",bindingTag:null,hueX:0,hueZ:-1,x:0,z:-1,overridden:false,editable:false,intensity:1,reactivity:1,calibrationOverridden:false}
  ];
  let approve=false, forceFailure=false, saveDelay=0, reassignOnCalibration=false;
  const dom=new JSDOM(html,{url:"http://127.0.0.1:8100/?"+(tv?"tv=1&":"")+"t=synthetic-token",runScripts:"dangerously",pretendToBeVisual:true,beforeParse(w){
    Object.defineProperty(w.navigator,"language",{value:"fr-FR"});
    w.scrollTo=()=>{};w.scrollBy=()=>{};w.HTMLElement.prototype.scrollIntoView=()=>{};
    // jsdom has no layout engine. Place controls in deterministic synthetic
    // rectangles to test spatial arrow selection, not actual TV geometry.
    w.HTMLElement.prototype.getBoundingClientRect=function(){
       const all=[...w.document.querySelectorAll("button,input,summary,select")],i=all.indexOf(this);
       return {left:20,right:220,top:50*i,bottom:50*i+40,width:200,height:40}
    };
    w.HTMLElement.prototype.getClientRects=function(){return [this.getBoundingClientRect()]};
    w.confirm=()=>approve;
    w.alert=()=>{};
    w.fetch=async (route, options)=>{
      const body=options.body?JSON.parse(options.body):null;
      assert.equal(options.headers["X-Token"],"synthetic-token");
      calls.push({route,body});
      let result={ok:true};
      if(route==="/api/state")result={...state};
      else if(route==="/api/settings"){
        if(forceFailure)result={ok:false,error:"synthetic-failure"};
        else Object.assign(state,body);
      }
      else if(route==="/api/profiles")result=profileReply();
      else if(route==="/api/profiles/select"){
        if(forceFailure)result={ok:false,error:"synthetic-failure"};
        else {state.activeProfile=body.active;Object.assign(state,profiles[body.active]);result=profileReply()}
      }
      else if(route==="/api/profiles/update"){
        if(forceFailure)result={ok:false,error:"synthetic-failure"};
        else {const {profile,...values}=body;profiles[profile]=values;if(state.activeProfile===profile)Object.assign(state,values);result=profileReply()}
      }
      else if(route==="/api/diagnostics")result={ok:true,selectedSource:"AUTO",effectiveSource:"MEASURED",receivedHz:24.8,changedHz:22.3,sentHz:25,failedReads:2,failedSends:1,restSuccessfulSends:10,restFailedSends:1,restSkippedSends:4,lastError:"source_read_failed",frameAgeMs:22,readLatencyMs:8,validReads:300,successfulSends:310,repeatedReads:10,
        received:[{side:"left",index:0,rgb:[255,12,4]}],mapped:[{channelId:2,rgb:[240,16,5]}],sent:[{channelId:2,rgb:[215,10,3]}]};
      else if(route==="/api/room"){
        if(body){
          if(forceFailure)result={ok:false,error:"synthetic-failure"};
          else if(["straight","left-l","right-l"].includes(body.sofaType)&&Object.keys(body).length===1)state.sofaType=body.sofaType;
          else result={ok:false,error:"invalid sofa type"};
        }
        if(result.ok)result={ok:true,sofaType:state.sofaType};
      }
      else if(route==="/api/positions"&&!body)result={ok:true,sofaType:state.sofaType,areaId:state.areaId,channels:channels.map(x=>({...x}))};
      else if(route==="/api/positions/reset"){
        const c=channels.find(x=>x.channelId===body.channelId);assert.equal(body.bindingTag,c.bindingTag);Object.assign(c,{x:c.hueX,z:c.hueZ,overridden:false});
      }
      else if(route==="/api/positions"){
        if(saveDelay)await sleep(saveDelay);
        const c=channels.find(x=>x.channelId===body.channelId);assert.equal(body.bindingTag,c.bindingTag);Object.assign(c,{x:body.x,z:body.z,overridden:true});
      }
      else if(route==="/api/calibrations"||route==="/api/calibrations/reset"){
        if(forceFailure)result={ok:false,error:"synthetic-failure"};
        else {const c=channels.find(x=>x.channelId===body.channelId);assert.ok(c.editable);assert.equal(body.bindingTag,c.bindingTag);
          if(route.endsWith("/reset"))Object.assign(c,{intensity:1,reactivity:1,calibrationOverridden:false});
          else Object.assign(c,{intensity:body.intensity,reactivity:body.reactivity,calibrationOverridden:true});
          if(reassignOnCalibration){c.bindingTag="c".repeat(64);c.name="Replacement";c.x=c.hueX;c.z=c.hueZ;c.intensity=1;c.reactivity=1;c.overridden=false;c.calibrationOverridden=false;}
        }
      }
      else if(route==="/api/strips")result={ok:true,tv:{inch:55,auto:true}};
      else if(route==="/api/areas")result={ok:true,areas:[{id:"test-area",name:"Test",lights:["Play left","Play right"],channels:2}]};
      return {status:200,json:async()=>result};
    };
  }});
  const w=dom.window,d=w.document,$=s=>d.querySelector(s),click=s=>{assert.ok($(s),s);$(s).click()};
  try {
    await until(()=>$("#mode button"),"render settings");
    assert.equal(d.querySelector("h1").textContent,"Réglages");
    assert.equal(w.location.search,tv?"?tv=1":"");
    assert.equal(d.documentElement.classList.contains("tv"),tv);
    assert.equal(state.smoothingMs,300);
    click('[data-profile="game"]');await until(()=>state.smoothingMs===60,"game profile");
    await until(()=>$('[data-profile="game"]').classList.contains("on"),"game selection");
    click("#editProfiles");await until(()=>$("#saveProfile"),"profile editor");
    assert.equal($("#profileSmoothing").value,"60");
    const edit=(id,value)=>{const el=$(id);el.value=String(value);el.dispatchEvent(new w.Event("input",{bubbles:true}))};
    edit("#profileBrightness",65);edit("#profileSaturation",120);click('[data-source="measured"]');
    forceFailure=true;click("#saveProfile");await until(()=>$("#profileFeedback").textContent.includes("synthetic-failure"),"profile error");forceFailure=false;
    assert.equal(profiles.game.brightness,1);
    click("#saveProfile");await until(()=>profiles.game.brightness===.65,"game settings saved");
    await until(()=>$("#profileFeedback")?.textContent.includes("Profil enregistré"),"game saved feedback");
    assert.equal(profiles.game.source,"measured");assert.equal(profiles.film.brightness,1);
    click('[data-edit-profile="film"]');await until(()=>$("#profileSmoothing")?.value==="300","film independent");
    edit("#profileSmoothing",150);click('[data-source="processed"]');click("#saveProfile");
    await until(()=>profiles.film.smoothingMs===150,"film settings saved");
    await until(()=>$("#profileFeedback")?.textContent.includes("Profil enregistré"),"film saved feedback");
    assert.equal(state.activeProfile,"game");
    click("#activateProfile");await until(()=>state.activeProfile==="film","film activated");
    await until(()=>$("#profileFeedback")?.textContent.includes("Profil activé"),"film active feedback");
    assert.equal(profiles.game.smoothingMs,60);assert.equal(profiles.game.brightness,.65);
    assert.equal(w.ambihueBack(),true);await until(()=>$("#mode button"),"profiles back");
    assert.equal(state.source,"processed");
    click("#diagnostics");await until(()=>$("#diagContent").textContent.includes("24.8"),"actual diagnostics");
    assert.ok($("#diagContent").textContent.includes("215 / 10 / 3"));
    assert.ok($("#diagContent").textContent.includes("Mesurée"));assert.ok($("#diagContent").textContent.includes("REST : réussis"));
    click("#diagBack");await until(()=>$("#mode button"),"diagnostics back");
    click('#mode [data-v="off"]');await until(()=>state.mode==="off","setting mode");
    await until(()=>$('[data-v="off"]').classList.contains("on"),"mode selection");
    forceFailure=true;click('#mode [data-v="always"]');await until(()=>$("#settingFeedback").textContent.includes("synthetic-failure"),"error feedback"); assert.equal(state.mode,"off");forceFailure=false;
    state.mode="ambilight";await until(()=>$('[data-v="ambilight"]').classList.contains("on"),"remote state change");
    if(tv){
      const first=$('#mode [data-v="ambilight"]');first.focus();
      first.dispatchEvent(new w.KeyboardEvent("keydown",{key:"ArrowDown",bubbles:true,cancelable:true}));
      assert.notEqual(d.activeElement,first);
    }
    click("#positions");await until(()=>$("#save"),"position page");
    assert.equal(state.areaId,"test-area");
    assert.equal($(".room-elevation").getAttribute("viewBox"),"0 0 640 360");
    assert.equal($("#marker").getAttribute("transform"),"translate(56 180)");
    assert.ok($("#marker title").textContent.includes("Play left"));
    const markerBeforeFurniture=$("#marker");
    const planStraight=$("[data-room-plan]").innerHTML;
    assert.equal($('[data-sofa="straight"]').getAttribute("aria-pressed"),"true");
    const beforeRoom=JSON.stringify(channels);
    if(tv) $('[data-sofa="left-l"]').focus();
    click('[data-sofa="left-l"]');
    await until(()=>$('[data-sofa="left-l"]').getAttribute("aria-pressed")==="true","left sofa persisted");
    if(tv)assert.equal(d.activeElement,$('[data-sofa="left-l"]'));
    assert.equal(state.sofaType,"left-l");
    assert.equal($("[data-room-plan]").getAttribute("data-sofa-shape"),"left-l");
    const planLeft=$("[data-room-plan]").innerHTML;
    assert.notEqual(planLeft,planStraight);
    assert.equal($("#marker"),markerBeforeFurniture);
    assert.equal(JSON.stringify(channels),beforeRoom);
    forceFailure=true;click('[data-sofa="right-l"]');
    await until(()=>$("#sofaFeedback").textContent.includes("synthetic-failure"),"sofa API error");
    assert.equal(state.sofaType,"left-l");forceFailure=false;
    click('[data-preset="x,0"]');assert.equal($("#px").value,"0");
    click('[data-sofa="right-l"]');
    await until(()=>$('[data-sofa="right-l"]').getAttribute("aria-pressed")==="true","right sofa persisted");
    assert.equal($("#px").value,"0"); // draft coordinates preserved
    assert.equal($("#marker").getAttribute("transform"),"translate(320 180)");
    assert.equal($("[data-room-plan]").getAttribute("data-sofa-shape"),"right-l");
    assert.notEqual($("[data-room-plan]").innerHTML,planLeft);
    assert.notEqual($("[data-room-plan]").innerHTML,planStraight);
    assert.equal(JSON.stringify(channels),beforeRoom);
    assert.deepEqual(calls.filter(c=>c.route==="/api/room"&&c.body).map(c=>c.body), [
      {sofaType:"left-l"},{sofaType:"right-l"},{sofaType:"right-l"}]);
    state.sofaType="straight"; // external client changes room independently
    await until(()=>$('[data-sofa="straight"]').getAttribute("aria-pressed")==="true","room external state change");
    assert.equal($("#px").value,"0");
    // Fixture matrix identity: click upper-right of elevation, not plan;
    // no position mutation until explicit user Save.
    const svg=$(".room-elevation");
    svg.getScreenCTM=()=>({inverse:()=>({})});
    svg.createSVGPoint=()=>({x:0,y:0,matrixTransform(){return {x:this.x,y:this.y}}});
    svg.dispatchEvent(new w.MouseEvent("click",{clientX:584,clientY:44,bubbles:true}));
    assert.equal($("#px").value,"1");assert.equal($("#pz").value,"1");
    assert.equal($("#marker").getAttribute("transform"),"translate(584 44)");
    assert.equal(calls.some(c=>c.route==="/api/positions"&&c.body),false);
    click('[data-preset="x,0"]');click('[data-preset="z,0"]');
    click('[data-channel="3"]');await sleep(60);assert.equal($("#px").value,"0"); // rejected discard
    approve=true;
    $('[data-channel-id="3"] circle').dispatchEvent(new w.MouseEvent("click",{bubbles:true}));await until(()=>$("#px")?.value==="1","switch position");
    click('[data-preset="z,1"]');assert.equal($("#pz").value,"1");
    forceFailure=false;
    saveDelay=100;click("#save");click('[data-channel="2"]');assert.equal($("#pz").value,"1");await until(()=>channels[1].overridden,"save placement");saveDelay=0;
    await until(()=>$("#positionError")?.textContent.includes("Position enregistrée"),"save confirmation");
    assert.deepEqual(calls.find(c=>c.route==="/api/positions"&&c.body).body,{areaId:"test-area",channelId:3,bindingTag:"b".repeat(64),x:1,z:1});
    click("#resetPosition");await until(()=>!channels[1].overridden,"reset");
    await until(()=>$("#positionError")?.textContent.includes("Position Hue rétablie"),"reset confirm");
    assert.ok($("#saveCalibration"));edit("#lampIntensity",55);edit("#lampReactivity",150);
    click('[data-preset="x,0"]'); // unsaved position must survive calibration save
    assert.equal(channels[1].x,1);
    forceFailure=true;click("#saveCalibration");await until(()=>$("#calibrationFeedback").textContent.includes("synthetic-failure"),"calibration error");
    forceFailure=false;assert.equal(channels[1].intensity,1);
    click("#saveCalibration");await until(()=>channels[1].intensity===.55,"calibration saved");
    await until(()=>$("#calibrationFeedback")?.textContent.includes("Calibration enregistrée"),"calibration confirmation");
    assert.equal($("#px").value,"0");assert.equal(channels[1].x,1);
    assert.equal(channels[0].intensity,1);assert.equal(channels[1].reactivity,1.5);
    edit("#lampIntensity",70);click("#save");
    await until(()=>channels[1].x===0,"position saved while other dirty");
    await until(()=>$("#positionError")?.textContent.includes("Position enregistrée"),"position confirmation");
    assert.equal($("#lampIntensity").value,"70");assert.equal(channels[1].intensity,.55);
    click("#resetCalibration");await until(()=>channels[1].intensity===1,"calibration reset");
    await until(()=>$("#calibrationFeedback")?.textContent.includes("Calibration rétablie"),"calibration reset confirmation");
    assert.equal($("#px").value,"0");assert.equal(channels[1].x,0);
    assert.equal(calls.some(c=>c.route.includes("identify")),false);
    click('[data-preset="x,-1"]');edit("#lampIntensity",45);
    reassignOnCalibration=true;click("#saveCalibration");
    await until(()=>$("#positionError")?.textContent.includes("lampe ou la zone a changé"),"reassigned lamp draft safely discarded");
    reassignOnCalibration=false;
    assert.equal($("#px").value,"1");assert.equal($("#lampIntensity").value,"100");
    assert.ok($("#marker title").textContent.includes("Replacement"));
    click('[data-channel="4"]');await until(()=>!$("#px")&&d.querySelector(".position-grid"),"locked gradient");
    assert.equal($("#save"),null);assert.equal($("#saveCalibration"),null);
    assert.equal($(".room-elevation").hasAttribute("data-editable"),false);
    if(tv)assert.equal(w.ambihueBack(),true);else click("#back");
    await until(()=>$("#mode button"),"back");
    click("#area");await until(()=>$("#list button"),"edit area");assert.equal(w.ambihueBack(),true);await until(()=>$("#mode button"),"area editor returns to settings");
    assert.equal(calls.some(c=>c.route==="/api/hue/discover"),false);
    click("#lights");await until(()=>$("#inch"),"TV size settings");
    forceFailure=true;click("#save");await until(()=>$("#settingFeedback").textContent.includes("synthetic-failure"),"TV size save error");forceFailure=false;
    assert.ok($("#inch"));w.ambihueBack();
    await until(()=>$("#mode button"),"back from TV size");
    assert.equal(w.localStorage.getItem("ambihue-token"),"synthetic-token");
    console.log(tv?"PASS TV UI: FR, auth, mode/error/remote update, independent complete profiles and measured diagnostics, calibration isolated, sofa persistence/error/focus/remote update, draft positions preserved, placement/discard/save/reset and gradients":"PASS phone UI: FR, auth, mode/error/remote update, independent complete profiles and measured diagnostics, calibration isolated, sofa persistence/error/remote update, draft positions preserved, placement/discard/save/reset and gradients");
  } finally {await sleep(50);w.close()}
}
(async()=>{await run(true);await run(false)})().catch(err=>{console.error(err);process.exitCode=1});
