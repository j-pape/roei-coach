// Huisstijl A + hulpfuncties voor de canvas-animaties
const C={primary:'#0B5CAD',accent:'#5CC8FF',navy:'#0B2A4A',navy2:'#124a80',text:'#12202E',muted:'#475766',bg:'#F6F9FC',tile:'#EAF1F8',line:'#D5DFEA',
  legs:'#2F80ED',trunk:'#F2994A',arms:'#EB5757',rest:'#9AA3AD',handle:'#111111',ok:'#2E9E4F',bad:'#B3261E',white:'#fff',light:'#CDEBFF'};
const FONT="'Ubuntu Sans','Ubuntu',sans-serif";
const clamp=(x,a=0,b=1)=>Math.max(a,Math.min(b,x));
const ease=(x)=>{x=clamp(x);return x<.5?4*x*x*x:1-Math.pow(-2*x+2,3)/2};
const lerp=(a,b,t)=>a+(b-a)*t;
const seg=(t,a,b)=>clamp((t-a)/(b-a)); // 0..1 tussen a en b
function bgNavy(g){const gr=g.createRadialGradient(1500,420,50,1200,500,1300);gr.addColorStop(0,'#124a80');gr.addColorStop(.6,'#0B2A4A');gr.addColorStop(1,'#08203a');g.fillStyle=gr;g.fillRect(0,0,1920,1080)}
function bgLight(g){g.fillStyle=C.bg;g.fillRect(0,0,1920,1080)}
function text(g,s,x,y,{size=40,weight=400,color=C.text,align='left',alpha=1,base='alphabetic',halo=null}={}){g.save();g.globalAlpha*=alpha;g.font=`${weight} ${size}px ${FONT}`;g.fillStyle=color;g.textAlign=align;g.textBaseline=base;if(halo){g.lineJoin='round';g.lineWidth=7;g.strokeStyle=halo;g.strokeText(s,x,y)}g.fillText(s,x,y);g.restore()}
function rrect(g,x,y,w,h,r,fill,stroke,lw=2){g.beginPath();g.roundRect(x,y,w,h,r);if(fill){g.fillStyle=fill;g.fill()}if(stroke){g.strokeStyle=stroke;g.lineWidth=lw;g.stroke()}}
function line(g,x1,y1,x2,y2,color,w=3,dash=null){g.save();g.strokeStyle=color;g.lineWidth=w;g.lineCap='round';if(dash)g.setLineDash(dash);g.beginPath();g.moveTo(x1,y1);g.lineTo(x2,y2);g.stroke();g.restore()}
function circle(g,x,y,r,fill,stroke,lw=2){g.beginPath();g.arc(x,y,r,0,Math.PI*2);if(fill){g.fillStyle=fill;g.fill()}if(stroke){g.strokeStyle=stroke;g.lineWidth=lw;g.stroke()}}
function poly(g,pts,color,w=4,close=false,dash=null){g.save();g.strokeStyle=color;g.lineWidth=w;g.lineJoin='round';g.lineCap='round';if(dash)g.setLineDash(dash);g.beginPath();let on=false;for(const p of pts){if(!p){on=false;continue}if(!on){g.moveTo(p[0],p[1]);on=true}else g.lineTo(p[0],p[1])}if(close)g.closePath();g.stroke();g.restore()}
// Scène-titel linksboven (kleine kop)
function heading(g,s,sub,alpha=1,dark=true){text(g,s,110,120,{size:64,weight:650,color:dark?C.white:C.text,alpha});if(sub)text(g,sub,110,176,{size:34,color:dark?C.light:C.muted,alpha});g.fillStyle=C.accent;g.globalAlpha*=alpha;g.beginPath();g.roundRect(110,196,92,6,3);g.fill();g.globalAlpha=1}
// skelet (MediaPipe-indices); alleen lichaam, geen gezichtspunten
const BONES=[[11,12],[11,23],[12,24],[23,24],[11,13],[13,15],[12,14],[14,16],[23,25],[25,27],[24,26],[26,28]];
const BONES_R=[[12,24],[12,14],[14,16],[24,26],[26,28],[11,12],[23,24]];
function skeleton(g,pts,{side='right',w=7,all=false,alpha=1,joint=11}={}){ // pts: 33x[x,y,v] in schermpixels
  g.save();g.globalAlpha*=alpha;
  const set=all?BONES:(side==='right'?[[12,24],[12,14],[14,16],[24,26],[26,28]]:[[11,23],[11,13],[13,15],[23,25],[25,27]]);
  for(const [a,b] of set){if(!pts[a]||!pts[b])continue;line(g,pts[a][0],pts[a][1],pts[b][0],pts[b][1],'rgba(5,18,31,.55)',w+6);}
  for(const [a,b] of set){if(!pts[a]||!pts[b])continue;line(g,pts[a][0],pts[a][1],pts[b][0],pts[b][1],'#fff',w);}
  const jt=all?[11,12,13,14,15,16,23,24,25,26,27,28]:(side==='right'?[12,14,16,24,26,28]:[11,13,15,23,25,27]);
  for(const i of jt){if(!pts[i])continue;circle(g,pts[i][0],pts[i][1],joint,C.accent,C.navy,3.5)}
  g.restore();
}
// One Euro-filter (zoals docs/analyse-algoritmes.md hoofdstuk 2)
function oneEuro(xs,dt,minCutoff=1.5,beta=20,dCut=1.0){const a=(fc)=>1/(1+(1/(2*Math.PI*fc))/dt);const out=[];let xp=null,dxp=0;for(const x of xs){if(xp===null){xp=x;out.push(x);continue}const dx=(x-xp)/dt;const ad=a(dCut);dxp=ad*dx+(1-ad)*dxp;const fc=minCutoff+beta*Math.abs(dxp);const ax=a(fc);xp=ax*x+(1-ax)*xp;out.push(xp)}return out}
