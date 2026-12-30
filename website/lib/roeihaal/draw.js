// Canvas drawing of the stroke page (top view, side view, hull speed, force curves). Ported from the original page;
// display texts come in through T (i18n/nl.ts, key roeihaal). Canvas cannot read CSS variables: keep the colours in step with assets/main.css.
import{TR,MISS,IN,S01,DT,rad,sims,simOf,recs,dur,hull,at}from'./model.js';
export const FONT='"Ubuntu Sans","Liberation Sans",Arial,sans-serif';
export const INK='#12202e',WATER='#14477a',RED='#b3261e',MUTE='#475766';
const DARK='#030a12',BLADE='#ff6a52',AXIS='#8a99a8',RIPPLE='rgba(92,200,255,.35)';

export function createDraw(T){
const hash=n=>{const x=Math.sin(n*127.1)*43758.5453;return x-Math.floor(x)};
const phase=q=>{const P=T.phases;return q.drive&&q.air?P.early:q.wait?P.late:!q.drive?(q.z<(q.rc.ha||.2)?P.hands:q.z<(q.rc.stil||0)?P.pause:q.z<.55?[P.recovery,T.recs[q.rc.id].say]:q.z<.82?P.feather:P.ready):q.p<.15?P.catch:q.p<.45?P.legs:q.p<.75?P.body:P.arms};
const pct=x=>(x*100).toFixed(1).replace('.',',')+'%';
function txt(c,s,x,y,size,col,w=500,al='left'){c.font=w+' '+size+'px '+FONT;c.fillStyle=col;c.textAlign=al;c.fillText(s,x,y)}
// 1 = flat blade, 0 = square; feathering ends well before the catch
const flat=q=>q.drive?0:S01(q.z/.08)*(1-S01((q.z-.55)/.25));
function scene(c,x,y,w,h,sim,q){
  const b=sim.b,sc=Math.min(w/7.2,h/7.1),X=q.X,cx=x+w*.5,cy=y+h/2;
  c.save();c.beginPath();c.rect(x,y,w,h);c.clip();c.fillStyle=WATER;c.fillRect(x,y,w,h);
  const px=m=>cx+(m-X)*sc,py=m=>cy+m*sc;
  c.strokeStyle=RIPPLE;c.lineWidth=2;c.lineCap='round';
  const half=w/2/sc+1;
  for(let i=Math.floor((X-half)/.45);i<(X+half)/.45;i++){const yy=(hash(i)-.5)*h/sc,l=.25+hash(i+.5)*.5;
    c.beginPath();c.moveTo(px(i*.45),py(yy));c.quadraticCurveTo(px(i*.45+l/2),py(yy)-4,px(i*.45+l),py(yy));c.stroke()}
  const spread=b.sw?.84:.8,inb=IN(b),focus=Math.floor(b.n/2),gap=1.4;
  const sides=i=>b.sw?[(i-focus)%2?-1:1]:[1,-1];
  // bladbaan ligt stil in het water
  const pos=(s,k,side)=>({x:k*q.dist+b.v*s.t-Math.sin(s.th)*sim.L,y:side*(spread+Math.cos(s.th)*sim.L)});
  for(const side of sides(focus))for(const k of [q.k-1,q.k]){if(k<0)continue;
    const lim=k===q.k&&q.drive?q.t:9,old=k<q.k;let prev=null;
    c.globalAlpha=old?.3:1;
    for(let i=0;i<sim.s.length;i+=8){const s=sim.s[i];if(s.t>lim)break;if(s.p<sim.miss)continue;const o=pos(s,k,side);
      if(prev){c.strokeStyle='#fff';c.lineWidth=1.5+6*s.F;c.beginPath();c.moveTo(px(prev.x),py(prev.y));c.lineTo(px(o.x),py(o.y));c.stroke()}prev=o;
      if(i%56===0){const d={x:-Math.sin(s.th)*.24,y:side*Math.cos(s.th)*.24};c.strokeStyle='#5cc8ff';c.lineWidth=2;c.beginPath();c.moveTo(px(o.x-d.x),py(o.y-d.y));c.lineTo(px(o.x+d.x),py(o.y+d.y));c.stroke()}}
    c.globalAlpha=1}
  // romp
  const mid=X+((b.n-1)/2-focus)*gap,hl=b.len/2;
  c.fillStyle='#fff';c.beginPath();c.moveTo(px(mid-hl),cy);c.bezierCurveTo(px(mid-hl*.5),py(-.36),px(mid+hl*.5),py(-.36),px(mid+hl),cy);c.bezierCurveTo(px(mid+hl*.5),py(.36),px(mid-hl*.5),py(.36),px(mid-hl),cy);c.fill();
  const arrows=[];
  for(let i=0;i<b.n;i++){const ox=X+(i-focus)*gap,main=i===focus,th=q.th,sn=Math.sin(th),co=Math.cos(th);
    c.globalAlpha=main?1:.45;
    const hx=ox+sn*inb,prog=(th/rad-b.a[0])/(b.a[1]-b.a[0]),sx=hx+.62-.34*Math.max(0,prog-.55)/.45;
    const hands=[];
    for(const side of sides(i)){
      const hy=side*(spread-co*inb),bx=ox-sn*sim.L,by=side*(spread+co*sim.L);
      c.strokeStyle='#d5dfea';c.lineWidth=2;c.beginPath();c.moveTo(px(ox-.25),py(side*.2));c.lineTo(px(ox),py(side*spread));c.lineTo(px(ox+.25),py(side*.2));c.stroke();
      c.strokeStyle=DARK;c.lineWidth=.06*sc;c.beginPath();c.moveTo(px(hx),py(hy));c.lineTo(px(bx),py(by));c.stroke();
      const d={x:-sn*.25,y:side*co*.25};
      c.strokeStyle=main?BLADE:'#ffb0a3';c.lineWidth=(.09+.13*flat(q))*sc;c.lineCap='butt';c.beginPath();c.moveTo(px(bx-d.x),py(by-d.y));c.lineTo(px(bx+d.x),py(by+d.y));c.stroke();c.lineCap='round';
      hands.push([hx,hy]);if(b.sw)hands.push([hx-sn*.16,hy+side*co*.16]);
      if(main&&q.F>.03)arrows.push([bx,by,co,side*sn])}
    c.strokeStyle='#e9b48c';c.lineWidth=.09*sc;hands.forEach((p,j)=>{const s=b.sw?(j?sides(i)[0]:-sides(i)[0]):sides(i)[j];c.beginPath();c.moveTo(px(sx),py(s*.2));c.lineTo(px(p[0]),py(p[1]));c.stroke()});
    c.fillStyle='#f2c230';c.beginPath();c.ellipse(px(sx+.03),cy,.15*sc,.27*sc,0,0,7);c.fill();
    c.fillStyle='#5a3824';c.beginPath();c.arc(px(sx-.02),cy,.12*sc,0,7);c.fill();c.globalAlpha=1}
  if(q.air)for(const side of sides(focus)){const bx=px(X-Math.sin(q.th)*sim.L),by=py(side*(spread+Math.cos(q.th)*sim.L));
    c.setLineDash([7,6]);c.strokeStyle='#fff';c.lineWidth=3;c.beginPath();c.arc(bx,by,.42*sc,0,7);c.stroke();c.setLineDash([]);
    if(w>420)txt(c,T.canvas.notInWater,bx,by+(by>cy?-.42*sc-10:.42*sc+20),14,'#fff',600,'center')}
  for(const [bx,by,nx,ny] of arrows){const l=.25+1.15*q.F,ex=px(bx+nx*l),ey=py(by+ny*l),a=Math.atan2(ny,nx);
    c.lineCap='butt';
    for(const [col,g] of [['#fff',5],[RED,0]]){c.strokeStyle=c.fillStyle=col;c.lineWidth=6+g;c.beginPath();c.moveTo(px(bx),py(by));c.lineTo(ex,ey);c.stroke();
      const r=13+g;c.beginPath();c.moveTo(ex+Math.cos(a)*r,ey+Math.sin(a)*r);c.lineTo(ex+Math.cos(a+2.3)*r,ey+Math.sin(a+2.3)*r);c.lineTo(ex+Math.cos(a-2.3)*r,ey+Math.sin(a-2.3)*r);c.fill()}}
  txt(c,T.canvas.direction,x+w-16,y+26,14,'#fff',600,'right');
  c.restore()}
function plot(c,x,y,w,h,sim,o={}){
  const top=o.top||1.05,X=d=>x+(d+68)/114*w,Y=f=>y+h-f/top*h,a=sim.b.a,D=p=>a[0]+p*(a[1]-a[0]);
  const line=(f,dg)=>{c.beginPath();for(let i=0;i<=120;i++){const p=i/120;c[i?'lineTo':'moveTo'](X(dg(p)),Y(f(p)))}};
  c.lineCap='round';c.lineJoin='round';
  c.strokeStyle='#d5dfea';c.lineWidth=1;for(const f of [.5,1]){c.beginPath();c.moveTo(x,Y(f));c.lineTo(x+w,Y(f));c.stroke()}
  c.strokeStyle=AXIS;c.beginPath();c.moveTo(x,Y(0));c.lineTo(x+w,Y(0));c.stroke();
  c.beginPath();c.moveTo(X(0),y);c.lineTo(X(0),Y(0));c.stroke();
  line(sim.f,D);c.lineTo(X(a[0]),Y(0));c.fillStyle='rgba(179,38,30,.12)';c.fill();
  txt(c,'100%',x+w,Y(1)-5,13,MUTE,500,'right');
  if(o.ref){const r=o.ref.b.a;c.setLineDash([6,6]);c.strokeStyle=MUTE;c.lineWidth=2;line(o.ref.f,p=>r[0]+p*(r[1]-r[0]));c.stroke();c.setLineDash([])}
  c.strokeStyle=RED;c.lineWidth=3;line(sim.f,D);c.stroke();
  txt(c,T.canvas.catchAngle+' '+Math.abs(a[0])+'°',X(a[0]),Y(0)+18,13,MUTE);txt(c,T.canvas.square,X(0),Y(0)+18,13,MUTE,500,'center');txt(c,T.canvas.finishAngle+' '+a[1]+'°',X(a[1]),Y(0)+18,13,MUTE,500,'right');
  if(o.q){const d=o.q.th/rad,f=o.q.F;c.strokeStyle=INK;c.lineWidth=1.5;c.beginPath();c.moveTo(X(d),Y(0));c.lineTo(X(d),Y(f));c.stroke();c.fillStyle='#fff';c.beginPath();c.arc(X(d),Y(f),10,0,7);c.fill();c.fillStyle=RED;c.beginPath();c.arc(X(d),Y(f),7.5,0,7);c.fill()}}
const ms=v=>v.toFixed(1).replace('.',',')+' m/s';
function speed(c,x,y,w,h,sim,q){
  const X=d=>x+(d+68)/114*w,Y=v=>y+h-v/3.6*h,a=sim.b.a;
  const line=k=>{c.beginPath();sim.s.forEach((s,i)=>c[i?'lineTo':'moveTo'](X(s.th/rad),Y(s[k])))};
  c.lineJoin='round';c.strokeStyle='#d5dfea';c.lineWidth=1;for(const v of [1,2,3]){c.beginPath();c.moveTo(x,Y(v));c.lineTo(x+w,Y(v));c.stroke()}
  txt(c,'3 m/s',x+w,Y(3)-4,13,MUTE,500,'right');
  c.strokeStyle=AXIS;c.beginPath();c.moveTo(x,Y(0));c.lineTo(x+w,Y(0));c.moveTo(X(0),y);c.lineTo(X(0),Y(0));c.stroke();
  c.setLineDash([3,5]);c.strokeStyle=MUTE;c.lineWidth=2;line('h0');c.stroke();c.setLineDash([]);
  c.strokeStyle=WATER;c.lineWidth=3;line('hv');c.stroke();
  if(q.drive){const d=X(q.th/rad);c.strokeStyle=INK;c.lineWidth=1.5;c.beginPath();c.moveTo(d,Y(0));c.lineTo(d,Y(q.hv));c.stroke();c.fillStyle='#fff';c.beginPath();c.arc(d,Y(q.hv),9,0,7);c.fill();c.fillStyle=WATER;c.beginPath();c.arc(d,Y(q.hv),6.5,0,7);c.fill()}}
const wide=w=>w>=680;
const height=w=>wide(w)?Math.min(680,Math.max(600,w*.5625)):w*.92+540;
let ZH=210;const ZOOM=5;
function zij(c,w,h,b,q){
  const sc=Math.min(105,w/(b.len+.6)),cx=w/2,wy=h-52,hl=b.len/2,cm=q.trim*hl*100;
  c.fillStyle='#eaf1f8';c.fillRect(0,0,w,h);
  c.save();c.translate(cx,wy);c.rotate(q.trim*ZOOM);
  const P=(x,y)=>[x*sc,-y*sc],seg=(a,col,lw)=>{c.strokeStyle=col;c.lineWidth=lw*sc;c.lineCap=c.lineJoin='round';c.beginPath();a.forEach((p,i)=>c[i?'lineTo':'moveTo'](...P(...p)));c.stroke()};
  const sn=Math.sin(q.th),inb=IN(b),lean=(-25+41*q.s)*rad;
  for(let i=0;i<b.n;i++){const ox=(i-(b.n-1)/2)*1.4-.2,foot=[ox-.3,.16],hip=[ox+.13+.55*q.s,.28],sh=[hip[0]+.5*Math.sin(lean),hip[1]+.5*Math.cos(lean)],hand=[ox+sn*inb,.5];
    const dx=hip[0]-foot[0],dy=hip[1]-foot[1],d=Math.hypot(dx,dy),k=Math.sqrt(Math.max(0,.25-d*d/4)),knee=[(hip[0]+foot[0])/2-dy/d*k,(hip[1]+foot[1])/2+dx/d*k];
    seg([foot,knee,hip],DARK,.1);seg([hip,sh],'#f2c230',.17);seg([sh,hand],'#e9b48c',.07);
    c.fillStyle='#5a3824';c.beginPath();c.arc(...P(sh[0]+.14*Math.sin(lean),sh[1]+.2),.11*sc,0,7);c.fill()}
  if(b.id==='8+'){const x=-3.5*1.4-1.5;seg([[x,.2],[x-.06,.55]],WATER,.17);c.fillStyle='#5a3824';c.beginPath();c.arc(...P(x-.06,.76),.11*sc,0,7);c.fill()}
  c.fillStyle='#fff';c.strokeStyle=AXIS;c.lineWidth=1.5;c.beginPath();c.moveTo(...P(-hl,.16));c.quadraticCurveTo(...P(0,.26),...P(hl,.16));c.bezierCurveTo(...P(hl*.7,-.2),...P(-hl*.7,-.2),...P(-hl,.16));c.fill();c.stroke();c.restore();
  c.globalAlpha=.8;c.fillStyle=WATER;c.fillRect(0,wy,w,h-wy);c.globalAlpha=1;
  const hi=Math.abs(cm)<.05,f=v=>Math.abs(v).toFixed(1).replace('.',',')+' cm '+(v>0?T.canvas.down:T.canvas.up);
  txt(c,T.canvas.stern+' '+(hi?T.canvas.level:f(-cm)),12,h-16,15,'#fff',600);txt(c,T.canvas.bow+' '+(hi?T.canvas.level:f(cm)),w-12,h-16,15,'#fff',600,'right');
  if(w>560)txt(c,T.canvas.magnified(ZOOM),cx,h-16,13,'#fff',500,'center')}
function vaart(c,w,h,b,mode,rid,cid,q,m){
  c.clearRect(0,0,w,h);const sim=simOf(b.id,mode,cid),trap=cid==='trap',late=cid!=='op',o=hull(b,mode,rid,cid,false,m),ref=late?hull(b,mode,rid,'op',false,m):hull(b,mode,'even','op',false,m),all=recs.map(r=>hull(b,mode,r.id,'op',false,m)).concat(o);
  const lo=Math.floor(Math.min(...all.map(a=>a.min))*2)/2,hi=Math.ceil(Math.max(...all.map(a=>a.max))*2)/2,x0=62,y0=34,pw=w-x0-4,ph=h-y0-28,X=t=>x0+t/o.Tc*pw,Y=v=>y0+ph-(v-lo)/(hi-lo)*ph;
  c.fillStyle='#eaf1f8';c.fillRect(X(0),y0,X(sim.Td)-X(0),ph);if(late){const l=trap?X(0):X(sim.Td+TR),r=trap?X(sim.tm):w-4;c.fillStyle='#f8dcda';c.fillRect(l,y0,r-l,ph);txt(c,w>560?(trap?T.canvas.missed:T.canvas.still):'',(l+r)/2,y0+ph+20,14,RED,600,'center')}
  c.lineWidth=1;for(let v=Math.ceil(lo);v<=hi;v++){c.strokeStyle='#c9d6e5';c.beginPath();c.moveTo(x0,Y(v));c.lineTo(w,Y(v));c.stroke();txt(c,v+' m/s',x0-8,Y(v)+5,13,MUTE,500,'right')}
  txt(c,T.canvas.drive,X(sim.Td/2),y0+ph+20,14,INK,600,'center');txt(c,T.canvas.recovery,X(sim.Td+TR/2),y0+ph+20,14,INK,600,'center');
  const line=a=>{c.beginPath();a.v.forEach((v,i)=>c[i?'lineTo':'moveTo'](X((i+.5)*DT),Y(v)))};c.lineJoin='round';
  if(late||rid!=='even'){c.setLineDash([6,6]);c.strokeStyle=MUTE;c.lineWidth=2;line(ref);c.stroke();c.setLineDash([])}
  c.strokeStyle=WATER;c.lineWidth=3;line(o);c.stroke();
  const d=X(q.t);c.strokeStyle=INK;c.lineWidth=1.5;c.beginPath();c.moveTo(d,y0);c.lineTo(d,y0+ph);c.stroke();c.fillStyle='#fff';c.beginPath();c.arc(d,Y(q.vh),10,0,7);c.fill();c.fillStyle=WATER;c.beginPath();c.arc(d,Y(q.vh),7.5,0,7);c.fill();
  txt(c,T.canvas.hullSpeed+': '+ms(q.vh),x0,20,17,INK,700);if((late||rid!=='even')&&w>480)txt(c,late?T.canvas.dashedOnTime:T.canvas.dashedEven,w-4,20,13,MUTE,500,'right')}
function frame(c,w,h,id,mode,tau,rid,cid,m){
  const trap=cid==='trap',sim=simOf(id,mode,cid),ref=mode==='goed'?sims[id+mode]:sims[id+'goed'],q=at(sim,tau,rid,cid,m),W=wide(w),sw=W?w*.56:w,sh=W?h:w*.92;
  c.fillStyle='#fff';c.fillRect(0,0,w,h);scene(c,0,0,sw,sh,sim,q);
  const x=W?sw+26:16,y=W?0:sh-8,pw=w-x-(W?26:16),bad=mode!=='goed';
  txt(c,T.boats[sim.b.id].name,x,y+46,W?32:28,INK,700);
  txt(c,bad?T.modes[mode].name+': '+T.modes[mode].cue(Math.round((sim.pk.F-1)*100)):cid!=='op'?(trap?T.canvas.lengthLost(Math.round(MISS*(sim.b.a[1]-sim.b.a[0]))):T.canvas.lateCatch(T.cats[cid])):T.boats[sim.b.id].cue,x,y+72,Math.min(18,pw/(bad||cid!=='op'?23:18.5)),bad||cid!=='op'?RED:INK,600);
  const st=[[T.canvas.peakAt,Math.abs(sim.pk.th/rad)<.5?T.canvas.straight:Math.round(-sim.pk.th/rad)>=0?Math.round(-sim.pk.th/rad)+'° '+T.canvas.beforeSquare:Math.round(sim.pk.th/rad)+'° '+T.canvas.afterSquare],[T.canvas.driveTime,sim.Td.toFixed(2).replace('.',',')+' s'],[T.canvas.slip,pct(sim.loss)]];
  st.forEach((s,i)=>{const sx=x+[0,.46,.72][i]*pw;txt(c,s[0],sx,y+100,13,MUTE);txt(c,s[1],sx,y+121,17,INK,700)});
  const ph=h-y-376;
  txt(c,T.canvas.force,x,y+150,13,MUTE);
  if(bad||trap)txt(c,T.canvas.dashedGood,x+pw,y+150,13,MUTE,500,'right');
  plot(c,x,y+162,pw,ph,sim,{q,ref:bad||trap?ref:null,top:bad?1.75:1.05});
  const y2=y+162+ph+46;txt(c,T.canvas.handleSpeed,x,y2,13,MUTE);txt(c,ms(q.hv)+(q.drive||q.wait?'':' '+T.canvas.back),x+pw,y2,17,INK,700,'right');
  speed(c,x,y2+12,pw,94,sim,q);
  const f=phase(q);txt(c,f[0],x,h-30,20,INK,700);txt(c,f[1],x,h-10,15,INK)}
return{frame,zij,vaart,plot,height,wide,ms,txt}}
