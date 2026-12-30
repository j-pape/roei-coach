// Calculation model of the stroke per boat type: pure computation, no DOM and no display texts (those are in i18n/nl.ts).
// Copied verbatim from the owner's original page "Roeihaal per boottype"; only display strings were taken out of the data and comments translated.
// Do not change numbers or formulas: tests/browser/roeihaal.spec.ts guards the results.
const S=[-64,43],B=[-55,33];
const boats=[
{id:'1x',n:1,v:4.2,a:S,len:8.2,k:[[0,0],[.15,.5],[.3,.88],[.4,1],[.6,.9],[.8,.58],[1,0]]},
{id:'2x',n:2,v:4.7,a:S,len:10,k:[[0,0],[.15,.55],[.28,.89],[.38,1],[.6,.9],[.8,.58],[1,0]]},
{id:'2-',n:2,sw:1,v:4.5,a:B,len:10,k:[[0,0],[.15,.52],[.29,.88],[.39,1],[.6,.9],[.8,.58],[1,0]]},
{id:'4x',n:4,v:5.2,a:S,len:13,k:[[0,0],[.13,.6],[.25,.91],[.35,1],[.6,.91],[.8,.58],[1,0]]},
{id:'4-',n:4,sw:1,v:5.1,a:B,len:13,k:[[0,0],[.13,.58],[.25,.9],[.36,1],[.6,.91],[.8,.58],[1,0]]},
{id:'8+',n:8,sw:1,v:5.5,a:B,len:17.5,k:[[0,0],[.12,.66],[.22,.93],[.32,1],[.6,.92],[.8,.58],[1,0]]}];
const modes=[{id:'goed'},
{id:'laat',k:[[0,0],[.15,.18],[.35,.5],[.62,1],[.8,.8],[1,0]]},
{id:'piek',k:[[0,0],[.15,.25],[.3,.6],[.42,1],[.54,.6],[.8,.22],[1,0]]}];
const TR=1.5,SLOW=.25,FAST=.7,rad=Math.PI/180;
function spline(k){ // monotone cubic interpolation
  const n=k.length,d=[],m=[];
  for(let i=0;i<n-1;i++)d[i]=(k[i+1][1]-k[i][1])/(k[i+1][0]-k[i][0]);
  m[0]=d[0];m[n-1]=d[n-2];
  for(let i=1;i<n-1;i++)m[i]=d[i-1]*d[i]<=0?0:2*d[i-1]*d[i]/(d[i-1]+d[i]);
  return x=>{let i=0;while(i<n-2&&x>k[i+1][0])i++;const h=k[i+1][0]-k[i][0],t=(x-k[i][0])/h,a=t*t,b=a*t;
    return Math.max(0,(2*b-3*a+1)*k[i][1]+(b-2*a+t)*h*m[i]+(3*a-2*b)*k[i+1][1]+(b-a)*h*m[i+1])}}
const area=f=>{let s=0;for(let i=0;i<400;i++)s+=f((i+.5)/400)/400;return s};
let C=2;
const IN=b=>b.sw?1.02:.8; // inboard lever to the middle of the hands, m
const MISS=.1; // fraction of the arc you miss when you drive before the blade is locked in
function simulate(b,mode,miss=0){
  const g=spline(b.k),m=modes.find(x=>x.id===mode),raw=m.k?spline(m.k):g,sc=area(g)/area(raw),f=p=>p<miss?0:raw((p-miss)/(1-miss))*sc;
  const L=b.sw?2.35:1.8,A=b.sw?.125:.082,peak=b.sw?260:150,dt=.002,s=[];
  let th=b.a[0]*rad,t=0,x=0,work=0,waste=0;const e=b.a[1]*rad,r=e-th,t0=th;
  while(th<e&&t<4){const p=(th-t0)/r,F=f(p),u=Math.sqrt(F*peak/(500*C*A)),vb=u+b.v*Math.cos(th);
    s.push({t,th,p,F,u,hv:vb*IN(b)/L,h0:b.v*Math.cos(th)*IN(b)/L});work+=F*vb*dt;waste+=F*u*dt;th+=vb/L*dt;t+=dt}
  s.push({...s[s.length-1],t,th:e,p:1,F:0,u:0});
  let pk=s[0];for(const q of s)if(q.F>pk.F)pk=q;
  return{b,mode,miss,tm:miss?s.find(q=>q.p>=miss).t:0,f,g,L,s,Td:t,Tc:t+TR,loss:waste/work,pk,hmax:Math.max(...s.map(q=>q.hv)),D:t/SLOW+TR/FAST}}
{let lo=.3,hi=9;for(let i=0;i<40;i++){C=(lo+hi)/2;simulate(boats[0],'goed').loss>.215?lo=C:hi=C}}
const sims={};for(const b of boats)for(const m of modes){sims[b.id+m.id]=simulate(b,m.id);sims[b.id+m.id+'trap']=simulate(b,m.id,MISS)}
const simOf=(id,mode,cid)=>sims[id+mode+(cid==='trap'?'trap':'')];
// recovery: course of slide and trunk (z = 0 finish, 1 catch); in every style the hands leave first
const S01=x=>{x=Math.min(1,Math.max(0,x));return x*x*(3-2*x)};
const recs=[
{id:'even',g:z=>S01((z-.08)/.15)*S01((1-z)/.15)},
{id:'snel',g:z=>Math.max(0,z-.08)*S01((1-z)/.12)},
{id:'kort',ha:.15,stil:.27,g:z=>Math.max(0,z-.27)*S01((1-z)/.12)},
{id:'pauze',stil:.4,g:z=>S01((z-.4)/.12)*S01((1-z)/.12)}];
for(const r of recs){let c=0;r.P=[0];for(let i=0;i<300;i++)r.P.push(c+=r.g((i+.5)/300)/300);r.P=r.P.map(x=>x/c);r.G=z=>r.g(z)/c;
  r.pos=z=>{const i=Math.min(299,Math.floor(z*300));return r.P[i]+(r.P[i+1]-r.P[i])*(z*300-i)};r.hand=z=>.3*S01(z/(r.ha||.25))+.7*r.pos(z)}
// late catch: d seconds waiting at the front with the blade above the water
const cats=[{id:'op',d:0},{id:'laat',d:.1},{id:'veel',d:.25},{id:'trap',d:0}],wait=id=>cats.find(x=>x.id===id).d,dur=(sim,cid)=>sim.D+wait(cid)/SLOW;
// hull and rowers as two masses; drag k*v^2 with measured k per boat type (Kleshnev)
const KM={'1x':[3.19,17],'2x':[4.98,32],'2-':[4.98,32],'4x':[6.68,60],'4-':[6.68,58],'8+':[10.29,165]},RIDER=80,AMP=.6,DT=.01,hc={};
const BEAM={'1x':.28,'2x':.36,'2-':.36,'4x':.44,'4-':.44,'8+':.57}; // beam at the waterline, m
const DR=x=>S01(x/.3)*S01((1-x)/.3)/.7;
// m: rower mass (kg). A heavier crew sinks the hull deeper: drag grows with the square root of the total mass (assumption).
// The blade part (simulate) stays at the standard boat speed and does not depend on m.
function hull(b,mode,rid,cid='op',same=false,m=RIDER){ // same: keep the rate equal by sliding forward faster
  const key=[b.id,mode,rid,cid,same,m].join();if(hc[key])return hc[key];
  const sim=simOf(b.id,mode,cid),r=recs.find(x=>x.id===rid),[k80,mh]=KM[b.id],mr=b.n*m,M=mr+mh,k=k80*Math.sqrt(M/(b.n*RIDER+mh)),d=wait(cid),tr=same?TR-d:TR,Tc=sim.Td+tr+d,N=Math.round(Tc/DT),F=[],rel=[];
  for(let i=0;i<N;i++){const t=(i+.5)*DT;if(t<sim.Td){const q=sim.s[Math.min(sim.s.length-1,Math.round(t/.002))];F.push(q.F*Math.cos(q.th));rel.push(AMP*DR(t/sim.Td)/sim.Td)}
    else{F.push(0);const z=(t-sim.Td)/tr;rel.push(z<1?-AMP*r.G(z)/tr:0)}}
  const run=a=>{let u=b.v,v=[];for(let c=0;c<25;c++){v=[];for(let i=0;i<N;i++){const h=u-mr/M*rel[i];v.push(h);u+=(a*F[i]-k*h*Math.abs(h))/M*DT}}
    return{v,mean:v.reduce((x,y)=>x+y)/N,E:v.reduce((x,y)=>x+k*Math.abs(y)**3,0)*DT}};
  const solve=(goal,of)=>{let lo=0,hi=20000,o;for(let i=0;i<36;i++){const m=(lo+hi)/2;o=run(m);o.a=m;of(o)<goal?lo=m:hi=m}return o};
  // every stroke does the same work as the good, even, on time stroke at 80 kg (which defines the boat speed);
  // when driving too early the same force over a shorter stroke
  const o=cid==='trap'?run(hull(b,mode,rid,'op',false,m).a):mode==='goed'&&rid==='even'&&cid==='op'&&m===RIDER?solve(b.v,x=>x.mean):solve(hull(b,'goed','even').E,x=>x.E);o.Tc=Tc;
  let sb=0;o.s=rel.map(x=>sb+=x*DT/AMP);const B=BEAM[b.id],I=.5*B*b.len**3/12;o.trim=mr*AMP/(1000*I);
  o.min=Math.min(...o.v);o.max=Math.max(...o.v);o.slide=-Math.min(...rel);o.nd=Math.round(sim.Td/DT);
  o.X=[0];for(let i=o.nd;i<N;i++)o.X.push(o.X[o.X.length-1]+o.v[i]*DT);o.dist=b.v*sim.Td+o.X[o.X.length-1];
  return hc[key]=o}
function at(sim,tau,rid,cid,m=RIDER){const q=at0(sim,tau,rid,cid),o=hull(sim.b,sim.mode,rid,cid,false,m);q.dist=o.dist;
  q.X=q.k*o.dist+(q.drive?sim.b.v*q.t:sim.b.v*sim.Td+o.X[Math.min(o.X.length-1,Math.round((q.t-sim.Td)/DT))]);
  q.s=Math.min(1,Math.max(0,o.s[Math.min(o.s.length-1,Math.floor(q.t/DT))]));q.trim=o.trim*(q.s-.5);q.vh=o.v[Math.min(o.v.length-1,Math.floor(q.t/DT))];return q}
function at0(sim,tau,rid,cid){
  const D=dur(sim,cid),k=Math.floor(tau/D),r=tau-k*D,td=sim.Td/SLOW;
  if(r<td){const t=r*SLOW,q=sim.s[Math.min(sim.s.length-1,Math.round(t/.002))];return{...q,k,t,drive:true,air:q.p<sim.miss}}
  if(r>=sim.D)return{k,t:sim.Td+TR+(r-sim.D)*SLOW,drive:false,wait:true,air:true,rc:recs.find(x=>x.id===rid),F:0,u:0,hv:0,p:0,z:1,th:sim.b.a[0]*rad};
  const t=sim.Td+(r-td)*FAST,z=Math.min(1,(t-sim.Td)/TR),a=sim.b.a,rc=recs.find(x=>x.id===rid),e=.004,z0=Math.max(0,z-e),z1=Math.min(1,z+e);
  return{k,t,drive:false,rc,F:0,u:0,hv:(a[1]-a[0])*rad*(rc.hand(z1)-rc.hand(z0))/(z1-z0)/TR*IN(sim.b),p:1-z,z,th:(a[1]+(a[0]-a[1])*rc.hand(z))*rad}}
export{boats,modes,recs,cats,TR,SLOW,FAST,rad,IN,MISS,S01,DT,sims,simOf,wait,dur,hull,at};
export{KM,RIDER};export const CC=()=>C; // for start.js; C is the calibrated blade coefficient
