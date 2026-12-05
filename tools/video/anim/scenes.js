const SCENES={};
const loadImg=(src)=>new Promise((res)=>{const i=new Image();i.onload=()=>res(i);i.onerror=()=>res(null);i.src=src});

// ---------- eindkaart ----------
SCENES.endcard={
  init:async()=>({merk:await loadImg('merk.svg')}),
  draw(g,t,p,d,st){
    bgNavy(g);
    const a1=ease(seg(t,.2,1)),a2=ease(seg(t,1,1.8)),a3=ease(seg(t,2,2.8));
    if(st.merk){g.save();g.globalAlpha=a1;g.drawImage(st.merk,960-430,240+(1-a1)*20,230,230);g.restore()}
    text(g,'Roei-coach',960-170,380,{size:132,weight:650,color:C.white,alpha:a1});
    text(g,(p.tagline||'Technieksanalyse voor roeicoaches'),960-170,450,{size:44,color:C.light,alpha:a1});
    (p.lines||[]).forEach((l,i)=>text(g,l,960,600+i*76,{size:56,color:C.white,align:'center',alpha:a2*ease(seg(t,1+i*.4,1.8+i*.4))}));
    text(g,p.url||'roei-coach.nl',960,820,{size:104,weight:650,color:C.accent,align:'center',alpha:a3});
    (p.extra||[]).forEach((l,i)=>text(g,l,960,920+i*46,{size:34,color:C.light,align:'center',alpha:a3}));
  }};

// ---------- 2.1 + 2.2: goed beeld ----------
function topView(g,x,y,w,h,{angle=0,good=true,t=0,boatX=.2}){ // water + boot + telefoon + kijkkegel
  g.save();g.beginPath();g.roundRect(x,y,w,h,24);g.clip();
  g.fillStyle='#0f4a7a';g.fillRect(x,y,w,h);
  g.fillStyle='#1c6aa5';g.fillRect(x,y,w,h*.62);
  g.fillStyle='#2f7a45';g.fillRect(x,y+h*.78,w,h*.22); // oever
  const by=y+h*.36; const bx=x+w*boatX;
  // boot
  g.fillStyle='#fff';g.beginPath();g.roundRect(bx,by-16,w*.46,32,16);g.fill();
  circle(g,bx+w*.2,by-2,12,'#F2994A');circle(g,bx+w*.28,by-2,12,'#5CC8FF');
  // telefoon
  const px=x+w*.56,py=y+h*.82;
  g.save();g.translate(px,py);
  const dir=-Math.PI/2+angle; // omhoog + draaiing
  g.fillStyle='rgba(92,200,255,.28)';g.beginPath();g.moveTo(0,0);g.arc(0,0,h*.62,dir-.42,dir+.42);g.closePath();g.fill();
  g.strokeStyle='rgba(205,235,255,.7)';g.lineWidth=2;g.setLineDash([8,8]);g.beginPath();g.moveTo(0,0);g.lineTo(Math.cos(dir)*h*.62,Math.sin(dir)*h*.62);g.stroke();g.setLineDash([]);
  g.rotate(angle);rrect(g,-36,-20,72,40,8,'#05121f','#cdebff',3);
  g.restore();
  g.restore();
  return {px,py,by};
}
SCENES.goedbeeld={
  draw(g,t,p){
    bgNavy(g);const B=p.marks.b;
    const a=1-ease(seg(t,B-1.6,B-.8));
    if(t<B){
      g.save();g.globalAlpha=a;
      heading(g,'Een opname analyseren','Van video tot rapport',ease(seg(t,.2,1)));
      const k=ease(seg(t,1.2,2.4));
      topView(g,150,330,780,470,{angle:0,t});
      topView(g,990,330,780,470,{angle:-.9,t});
      text(g,'Goed beeld: van opzij',150+390,860,{size:42,weight:600,color:C.white,align:'center',alpha:k});
      text(g,'Schuin beeld: onbetrouwbaar',990+390,860,{size:42,weight:600,color:C.white,align:'center',alpha:k});
      // vinkje en kruis
      const ok=ease(seg(t,3,3.8)),no=ease(seg(t,4.6,5.4));
      circle(g,150+700,330+70,42*ok,C.ok);if(ok>.5){poly(g,[[150+682,330+70],[150+696,330+86],[150+722,330+54]],'#fff',9)}
      circle(g,990+700,330+70,42*no,C.bad);if(no>.5){line(g,990+684,330+54,990+716,330+86,'#fff',9);line(g,990+716,330+54,990+684,330+86,'#fff',9)}
      g.restore();
    } else {
      const u=t-B, ap=ease(seg(u,0,.8));
      g.globalAlpha=ap;
      heading(g,'Film van opzij','Loodrecht op de vaarrichting',1);
      const bx=.1+.5*clamp(u/16);
      const o=topView(g,170,300,1580,560,{angle:0,t:u,boatX:bx});
      // rechte hoek-markering
      const ang=ease(seg(u,1,2));
      g.save();g.globalAlpha=ang;line(g,o.px,o.py,o.px,o.by+16,C.accent,0);g.restore();
      text(g,'90°',o.px+22,o.py-110,{size:40,weight:600,color:C.white,alpha:ang});
      g.save();g.globalAlpha=ang;g.strokeStyle=C.white;g.lineWidth=3;g.beginPath();g.rect(o.px-28,o.py-70,28,28);g.stroke();g.restore();
      text(g,'vaarrichting →',1700,350,{size:34,weight:600,color:C.white,align:'right',alpha:ang});
      // pictogrammen
      const items=[['Telefoon liggend',3.5],['Dichtbij genoeg',5.5],['Stabiel',7.5]];
      items.forEach(([s,t0],i)=>{const k=ease(seg(u,t0,t0+.7));const cx=420+i*540,cy=950;
        g.save();g.globalAlpha=k;rrect(g,cx-230,cy-48,460,96,48,'rgba(255,255,255,.1)','rgba(205,235,255,.4)');
        circle(g,cx-170,cy,26,C.accent);poly(g,[[cx-182,cy],[cx-173,cy+10],[cx-158,cy-9]],C.navy,6);
        text(g,s,cx-128,cy+13,{size:36,weight:500,color:C.white});g.restore()});
      const k=ease(seg(u,9.5,10.2));
            g.save();g.globalAlpha=k;for(let i=0;i<10;i++){const kk=ease(seg(u,10+i*.25,10.4+i*.25));circle(g,1190+i*48,242,12*kk,C.accent)}
      text(g,'minstens 10 halen',1650,252,{size:34,color:C.light,align:'right'});g.restore();
      g.globalAlpha=1;
    }
  }};

// ---------- video 3: O-diagram ----------
const OD={x0:150,x1:1230,y0:230,y1:950,ymin:-6,ymax:8};
const odX=(g)=>OD.x0+(OD.x1-OD.x0)*g/100, odY=(v)=>OD.y1-(OD.y1-OD.y0)*(v-OD.ymin)/(OD.ymax-OD.ymin);
function odAxes(g,a=1){
  g.save();g.globalAlpha=a;rrect(g,OD.x0-70,OD.y0-40,OD.x1-OD.x0+110,OD.y1-OD.y0+130,24,'#F6F9FC');
  for(let v=-6;v<=8;v+=2){line(g,OD.x0,odY(v),OD.x1,odY(v),v===0?C.muted:C.line,v===0?3:1.5);text(g,String(v),OD.x0-14,odY(v)+8,{size:24,color:C.muted,align:'right'})}
  for(let k=0;k<=5;k++){line(g,odX(k*20),OD.y0,odX(k*20),OD.y1,C.line,1.5);text(g,k*20+'%',odX(k*20),OD.y1+34,{size:24,color:C.muted,align:'center'})}
  text(g,'T/s',OD.x0-50,OD.y0-6,{size:24,color:C.muted});g.restore();
}
function odPathPts(drive,rec,upTo=1,phase='both'){ // loop als puntenlijst; upTo = 0..1 over de hele lus (drive+recover)
  const pts=[];for(let i=0;i<=100;i++)pts.push([i,drive[i],'d']);for(let i=100;i>=0;i--)pts.push([i,rec[i],'r']);
  const n=Math.floor(pts.length*upTo);return pts.slice(0,Math.max(1,n)).map(([x,v])=>v==null?null:[odX(x),odY(v)])}
function loopCurve(g,d,key,col,w,upTo=1,alpha=1){g.save();g.globalAlpha*=alpha;poly(g,odPathPts(d.od.drive[key],d.od.recovery[key],upTo),col,w,upTo>=1);g.restore()}
const KEYS=[['legs',C.legs,'Benen'],['trunk',C.trunk,'Rug'],['arms',C.arms,'Armen']];
SCENES.oloop={
  draw(g,t,p,d){
    bgNavy(g);const M=p.marks; // M.s32 ... M.s37 (offsets in seconds)
    const side=(title,lines,a=1)=>{text(g,title,1330,330,{size:50,weight:650,color:C.white,alpha:a});lines.forEach((l,i)=>text(g,l,1330,400+i*52,{size:36,color:C.light,alpha:a}))};
    if(t<M.s37){
      heading(g,'Het O-diagram','',ease(seg(t,0,.8)));
      const aa=ease(seg(t,M.s32,M.s32+.8));odAxes(g,aa);
      // as-labels
      const l1=ease(seg(t,M.s32+3,M.s32+4)),l2=ease(seg(t,M.s32+6,M.s32+7)),l3=ease(seg(t,M.s32+9,M.s32+10));
      text(g,'0% = inpik',OD.x0,OD.y1+78,{size:34,weight:650,color:C.accent,alpha:l1*aa});
      text(g,'100% = uitpik',OD.x1,OD.y1+78,{size:34,weight:650,color:C.accent,align:'right',alpha:l2*aa});
      text(g,'snelheid',OD.x0+20,OD.y0+10,{size:34,weight:650,color:C.navy,alpha:l3*aa});
      if(t<M.s33){side('De assen',['Horizontaal: waar het','handvat is in de haal','Verticaal: snelheid'],aa)}
      // handvat-lus
      const tDrive=seg(t,M.s33,M.s34-.5),tRec=seg(t,M.s34,M.s35-.5);
      const up=tDrive*0.5+tRec*0.5;
      if(t>=M.s33){
        const full=t>=M.s35;
        loopCurve(g,d,'handle',C.handle,6,full?1:Math.max(.01,up));
        if(!full){const pts=odPathPts(d.od.drive.handle,d.od.recovery.handle,Math.max(.01,up));const e=pts[pts.length-1];if(e)circle(g,e[0],e[1],17,C.accent,C.navy,4)}
        if(t<M.s34){side('In de stuwfase',['Bij de inpik: stil','Dan versnellen en weer','vertragen tot de uitpik.','Boven de nul'],ease(seg(t,M.s33,M.s33+.8)));
          text(g,'stuwfase',odX(50),odY(6.3),{size:36,weight:650,color:C.navy})}
        else if(t<M.s35){side('Dan de recover',['Het handvat gaat terug,','onder de nul.','Samen: een lus, de O'],ease(seg(t,M.s34,M.s34+.8)));
          text(g,'recover',odX(50),odY(-5.3),{size:36,weight:650,color:C.navy});}
      }
      if(t>=M.s35){
        KEYS.forEach(([k,col],i)=>loopCurve(g,d,k,col,4.5,ease(seg(t,M.s35+i*1.6,M.s35+i*1.6+2))));
        const showRest=ease(seg(t,M.s35+5.5,M.s35+6.5));loopCurve(g,d,'rest',C.rest,3.5,1,showRest);
        if(t<M.s36){side('Wat zit erin',['zwart: handvat','benen + rug + armen','= de zwarte lijn','grijs: niet toegewezen'],ease(seg(t,M.s35,M.s35+.8)))}
        // legenda
        const leg=[['Handvat',C.handle],['Benen',C.legs],['Rug',C.trunk],['Armen',C.arms],['niet toegewezen',C.rest]];
        leg.forEach(([s,c],i)=>{const k=ease(seg(t,M.s35+i*1.2,M.s35+i*1.2+.6));g.save();g.globalAlpha=k;rrect(g,1330,640+i*56,40,10,5,c);text(g,s,1390,654+i*56,{size:34,color:C.white});g.restore()});
      }
      if(t>=M.s36){
        const k=ease(seg(t,M.s36,M.s36+.8));
        g.save();g.globalAlpha=k*.62;g.fillStyle='#F6F9FC';g.fillRect(OD.x0,odY(0)+3,OD.x1-OD.x0,OD.y1-odY(0));g.restore();text(g,'recover (gedimd)',odX(50),odY(-3),{size:34,weight:650,color:C.muted,align:'center',alpha:k});
        const pk=KEYS.map(([key,col])=>{const a=d.od.drive[key];let m=0,mi=0;a.forEach((v,i)=>{if(v!=null&&v>m){m=v;mi=i}});return [mi,m,col]}).sort((a,b)=>a[0]-b[0]);
        pk.forEach(([mi,m,col],i)=>{const kk=ease(seg(t,M.s36+1.5+i*1.6,M.s36+2.2+i*1.6));g.save();g.globalAlpha=kk;circle(g,odX(mi),odY(m),24,col,'#fff',4);text(g,String(i+1),odX(mi),odY(m)+10,{size:30,weight:700,color:'#fff',align:'center'});g.restore()});
        side('In de stuwfase',['1  benen','2  rug','3  armen'],k);
      }
    } else {
      const u=t-M.s37,a=ease(seg(u,0,.8));
      g.globalAlpha=a;heading(g,'De volgorde','Schematisch voorbeeld, niet gemeten',1);
      const panels=[['Volgorde klopt',[25,50,78],C.ok],['Rug opent te vroeg',[28,16,78],C.bad]];
      panels.forEach(([title,pk,col],pi)=>{
        const x0=150+pi*870,y0=330,w=780,h=560;rrect(g,x0,y0,w,h,24,'#F6F9FC');
        text(g,title,x0+30,y0+60,{size:44,weight:650,color:col});
        line(g,x0+40,y0+h-80,x0+w-30,y0+h-80,C.muted,2);
        const ks=[[C.legs,pk[0],'benen'],[C.trunk,pk[1],'rug'],[C.arms,pk[2],'armen']];
        ks.forEach(([c,mu,lab],i)=>{
          const k=ease(seg(u,1+i*1.2+pi*4.5,2.6+i*1.2+pi*4.5));
          const pts=[];for(let x=0;x<=100;x+=1){const v=Math.exp(-Math.pow((x-mu)/13,2));if(x<=k*100)pts.push([x0+40+(w-70)*x/100,y0+h-80-v*(h-210)*(i===0?1:.82)])}
          poly(g,pts,c,6);
          if(k>.99){circle(g,x0+40+(w-70)*mu/100,y0+h-80-(h-210)*(i===0?1:.82),11,c);text(g,String(i+1),x0+40+(w-70)*mu/100,y0+h-80-(h-210)*(i===0?1:.82)-22,{size:30,weight:700,color:c,align:'center'})}
        });
        text(g,'stuwfase: van inpik naar uitpik',x0+w/2,y0+h-30,{size:26,color:C.muted,align:'center'});
        if(pi===1&&u>7){const kk=ease(seg(u,7,8));text(g,'oranje piek vóór blauw',x0+w-30,y0+130,{size:34,weight:600,color:C.bad,align:'right',alpha:kk})}
      });
      g.globalAlpha=1;
      const k=ease(seg(u,M.recover||11,(p.recover||8)+1));
      text(g,'Recover: armen en rug eerst terug, de benen als laatste',960,1000,{size:40,weight:500,color:C.light,align:'center',alpha:k});
    }
  }};

// ---------- overlays op de roeibeelden ----------
function clipMap(p,t){const c=p.crop;const ts=p.ss+t*(p.speed||1);const cx=clamp(c.x0+c.sx*ts,0,1920-c.w);const cy=c.y0;
  return {ts,i:Math.min(799,Math.round(ts*30)),pt:(x,y)=>[(x-cx)*c.zoom,(y-cy)*c.zoom]}}
function screenPts(frame,m){return frame?frame.map(([x,y,v])=>{const q=m.pt(x*1920,y*1080);return [q[0],q[1],v]}):null}
SCENES.skeletonOverlay={ // 1.2: skelet over de roeier + label
  draw(g,t,p,d){const m=clipMap(p,t);const a=ease(seg(t,.5,1.3));
    const pts=screenPts(d.slag[m.i],m);const bow=screenPts(d.boeg[m.i],m);
    g.globalAlpha=a;if(pts)skeleton(g,pts,{side:d.side,w:7,joint:10});g.globalAlpha=1;
    const k=ease(seg(t,1.2,2));rrect(g,110,900,430,86,43,'rgba(11,42,74,.82)','rgba(92,200,255,.6)');text(g,'Skelet uit video',150,958,{size:44,weight:600,color:C.white,alpha:k})}};
SCENES.pose33={ // 4.2
  draw(g,t,p,d){const m=clipMap(p,t);const f=d.slag[m.i];const pts=screenPts(f,m);if(!pts)return;
    const k=ease(seg(t,2.5,8));const n=Math.floor(k*33);
    for(let i=0;i<n;i++)circle(g,pts[i][0],pts[i][1],7+((i<11)?-1:2),i<11?'rgba(205,235,255,.8)':C.accent,C.navy,2);
    const sk=ease(seg(t,p.marks.skel,p.marks.skel+1.5));skeleton(g,pts,{all:true,w:6,joint:9,alpha:sk});
    // groepslabels
    const groups=[['schouders',[11,12],p.marks.g0],['ellebogen',[13,14],p.marks.g0+1.4],['polsen',[15,16],p.marks.g0+2.8],['heupen',[23,24],p.marks.g0+4.2],['knieën',[25,26],p.marks.g0+5.6],['enkels',[27,28],p.marks.g0+7]];
    groups.forEach(([s,ix,t0])=>{const kk=ease(seg(t,t0,t0+.4))*(1-ease(seg(t,t0+1.3,t0+1.6)));if(kk>0){const q=pts[ix[0]];circle(g,q[0],q[1],26*kk,null,'#fff',4);text(g,s,q[0]-40,q[1]-44,{size:40,weight:600,color:C.white,align:'right',alpha:kk})}});
    rrect(g,110,60,610,86,43,'rgba(11,42,74,.82)','rgba(92,200,255,.6)');text(g,'MediaPipe: 33 punten',150,118,{size:44,weight:600,color:C.white,alpha:ease(seg(t,.5,1.3))});
    // filter-inzet: ruw vs gladgestreken, pols (x) over 3 s
    const fa=ease(seg(t,p.marks.filter,p.marks.filter+.8));if(fa>0){
      const bx=1180,by=620,bw=660,bh=360;g.save();g.globalAlpha=fa;rrect(g,bx,by,bw,bh,24,'rgba(11,42,74,.88)','rgba(92,200,255,.5)');
      const i0=Math.max(0,m.i-45);const idx=[];for(let i=i0;i<i0+90&&i<800;i++)idx.push(i);
      const raw=idx.map(i=>d.slag[i]?d.slag[i][15][0]*1920:null);
      const ok=raw.every(v=>v!=null);if(ok){const sm=oneEuro(raw,1/30);const lo=Math.min(...raw),hi=Math.max(...raw);const X=(j)=>bx+40+(bw-80)*j/89,Y=(v)=>by+bh-70-(bh-150)*(v-lo)/(hi-lo+1e-6);
        poly(g,raw.map((v,j)=>[X(j),Y(v)]),'rgba(235,87,87,.9)',3);poly(g,sm.map((v,j)=>[X(j),Y(v)]),C.accent,5);}
      text(g,'pols, ruw en gladgestreken',bx+30,by+52,{size:30,weight:600,color:C.white});
      rrect(g,bx+30,by+bh-48,36,8,4,'rgba(235,87,87,.9)');text(g,'ruw',bx+76,by+bh-38,{size:26,color:C.light});rrect(g,bx+170,by+bh-48,36,8,4,C.accent);text(g,'filter',bx+216,by+bh-38,{size:26,color:C.light});
      g.restore()}
  }};
function angleDeg(a,b,c){const v1=[a[0]-b[0],a[1]-b[1]],v2=[c[0]-b[0],c[1]-b[1]];const cs=(v1[0]*v2[0]+v1[1]*v2[1])/(Math.hypot(...v1)*Math.hypot(...v2));return Math.acos(clamp(cs,-1,1))*180/Math.PI}
function arc3(g,a,b,c,col,r,label,alpha=1){ // hoekboog op punt b
  const a1=Math.atan2(a[1]-b[1],a[0]-b[0]),a2=Math.atan2(c[1]-b[1],c[0]-b[0]);let d=a2-a1;while(d>Math.PI)d-=2*Math.PI;while(d<-Math.PI)d+=2*Math.PI;
  g.save();g.globalAlpha*=alpha;g.strokeStyle=col;g.lineWidth=7;g.beginPath();g.arc(b[0],b[1],r,a1,a1+d,d<0);g.stroke();
  const mid=a1+d/2;text(g,label,b[0]+Math.cos(mid)*(r+54),b[1]+Math.sin(mid)*(r+54)+12,{size:38,weight:650,color:'#fff',align:'center'});g.restore()}
SCENES.hoeken={ // 4.3
  draw(g,t,p,d){const m=clipMap(p,t);const pts=screenPts(d.slag[m.i],m);if(!pts)return;skeleton(g,pts,{side:d.side,w:7,joint:10});
    const R=d.side==='right';const sh=pts[R?12:11],el=pts[R?14:13],wr=pts[R?16:15],hp=pts[R?24:23],kn=pts[R?26:25],an=pts[R?28:27];
    const k1=ease(seg(t,p.marks.a,p.marks.a+.8)),k2=ease(seg(t,p.marks.a+2.2,p.marks.a+3)),k3=ease(seg(t,p.marks.a+4.4,p.marks.a+5.2)),k4=ease(seg(t,p.marks.a+7,p.marks.a+7.8));
    arc3(g,hp,kn,an,C.legs,46,Math.round(angleDeg(hp,kn,an))+'°',k1);arc3(g,sh,hp,kn,C.trunk,46,Math.round(angleDeg(sh,hp,kn))+'°',k2);arc3(g,sh,el,wr,C.arms,36,Math.round(angleDeg(sh,el,wr))+'°',k3);
    // romplengte-lijn
    g.save();g.globalAlpha=k4;line(g,sh[0],sh[1],hp[0],hp[1],'#FFD166',8,[14,10]);text(g,'1 romplengte',(sh[0]+hp[0])/2-30,(sh[1]+hp[1])/2,{size:34,weight:600,color:'#FFD166',align:'right'});
    line(g,hp[0],hp[1]+60,wr[0],hp[1]+60,'#fff',5);text(g,'hand t.o.v. heup',(hp[0]+wr[0])/2,hp[1]+110,{size:32,weight:600,color:'#fff',align:'center'});g.restore();
    const lab=[['knie',C.legs,k1],['heup',C.trunk,k2],['elleboog',C.arms,k3]];lab.forEach(([s,c,k],i)=>{g.save();g.globalAlpha=k;rrect(g,110+i*270,60,250,64,32,'rgba(11,42,74,.85)',c,4);text(g,s,235+i*270,104,{size:36,weight:600,color:'#fff',align:'center'});g.restore()});
  }};

// ---------- 4.4 + 4.5: slagen vinden ----------
SCENES.slagen={
  draw(g,t,p,d){
    bgNavy(g);heading(g,'Halen vinden','Uit de beweging van het handvat',1);
    const x0=150,x1=1770,y0=300,y1=820,T0=0.5,T1=13.5,xp=x0+230;const X=(ts)=>xp+(x1-xp)*(ts-T0)/(T1-T0);
    const hv=d.hand;const lo=Math.min(...hv.slice(15,420)),hi=Math.max(...hv.slice(15,420));const Y=(v)=>y1-(y1-y0)*(v-lo)/(hi-lo);
    rrect(g,x0-50,y0-92,x1-x0+100,y1-y0+292,24,'#F6F9FC');line(g,xp-20,y0-30,xp-20,y1+20,C.line,2);
    const pr=ease(seg(t,.3,p.marks.catchEnd));const tc=T0+(T1-T0)*pr;
    const pts=[];for(let i=Math.floor(T0*30);i<=Math.floor(T1*30);i++){const ts=i/30;if(ts<=tc)pts.push([X(ts),Y(hv[i])])}
    poly(g,pts,C.primary,5);
    text(g,'handen bij',x0-30,y0-4,{size:26,color:C.muted});text(g,'de voeten',x0-30,y0+28,{size:26,color:C.muted});text(g,'handen bij',x0-30,y1-24,{size:26,color:C.muted});text(g,'het lichaam',x0-30,y1+8,{size:26,color:C.muted});
    // detectie
    const cs=d.detCatch.filter(v=>v>T0&&v<T1),fs=d.detFinish.filter(v=>v>T0&&v<T1);
    cs.forEach((v,i)=>{if(v<=tc){const y=Y(hv[Math.round(v*30)]);circle(g,X(v),y,13,C.ok,'#fff',3)}});
    fs.forEach((v)=>{if(v<=tc){const y=Y(hv[Math.round(v*30)]);circle(g,X(v),y,13,C.bad,'#fff',3)}});
    const lk=ease(seg(t,p.marks.catchStart,p.marks.catchStart+.8));
    g.save();g.globalAlpha=lk;circle(g,x0+30,y1+70,13,C.ok);text(g,'inpik (handen het dichtst bij de voeten)',x0+56,y1+80,{size:28,color:C.text});circle(g,x0+700,y1+70,13,C.bad);text(g,'uitpik',x0+726,y1+80,{size:28,color:C.text});g.restore();
    // spm
    const sp=ease(seg(t,p.marks.spm,p.marks.spm+.8));
    if(sp>0&&cs.length>2){g.save();g.globalAlpha=sp;const a=cs[1],b=cs[2];line(g,X(a),y0-34,X(b),y0-34,C.accent,6);line(g,X(a),y0-50,X(a),y0-18,C.accent,4);line(g,X(b),y0-50,X(b),y0-18,C.accent,4);
      text(g,(b-a).toFixed(1).replace('.',',')+' s',(X(a)+X(b))/2,y0-58,{size:36,weight:650,color:C.navy,align:'center',halo:'#F6F9FC'});
      text(g,'slagen per minuut = 60 : '+(b-a).toFixed(1).replace('.',','),1770,y1+100,{size:34,weight:650,color:C.navy,align:'right'});g.restore()}
    // 4.5: coach-markeringen en vaste correctie
    const cc=ease(seg(t,p.marks.cal,p.marks.cal+.8));
    if(cc>0){g.save();g.globalAlpha=cc;
      d.coachCycles.slice(0,6).forEach(c=>{const v=c[0];if(v>T0&&v<T1){line(g,X(v),y0-10,X(v),y1+10,'#E0A100',4,[10,8])}});
      const a=d.coachCycles[1][0],b=d.detCatch[1];
      text(g,'coach',X(a)-10,y0+80,{size:28,weight:650,color:'#B07F00',align:'right',halo:'#F6F9FC'});
      text(g,'gevonden',X(b)+10,y0+80,{size:28,weight:650,color:C.ok,align:'left',halo:'#F6F9FC'});
      g.restore();
      const ar=ease(seg(t,p.marks.cal+1.2,p.marks.cal+2.4));
      if(ar>0){g.save();g.globalAlpha=ar;line(g,X(a),y1-120,X(b),y1-120,C.bad,6);text(g,'tot ≈ 0,3 s te laat',X(a),y1+132,{size:32,weight:650,color:C.bad,align:'left'});line(g,(X(a)+X(b))/2,y1-120,(X(a)+X(b))/2,y1+104,C.bad,2,[6,6]);g.restore()}
      const sh=ease(seg(t,p.marks.cal+4,p.marks.cal+5.5));
      if(sh>0){g.save();g.globalAlpha=sh;const x1w=X(d.detCatch[2]),x0w=X(d.detCatch[1]);const dx=-(X(b)-X(a))*sh;g.fillStyle='rgba(11,92,173,.18)';g.fillRect(x0w+dx,y0-10,x1w-x0w,y1-y0+20);
        text(g,'het venster voor de cijfers schuift vroeger',x0w+dx,y1+176,{size:30,weight:650,color:C.primary});g.restore()}
    }
  }};

// ---------- 4.6: snelheden van benen, rug en armen ----------
SCENES.segmenten={
  draw(g,t,p,d){
    bgNavy(g);heading(g,'Snelheid van het handvat','Som van drie bewegingen',1);
    // skelet op een vast moment (net na de inpik)
    const fi=Math.round(p.frame*30);const pts0=d.slag[fi];const sx=1.9,ox=-40,oy=-380; // ruwe schaling naar linkerpaneel
    const P=(i)=>[ (pts0[i][0]*1920-pts0[24][0]*1920)*sx+420, (pts0[i][1]*1080-pts0[24][1]*1080)*sx+560 ];
    const R=d.side==='right';const sh=P(R?12:11),hp=P(R?24:23),wr=P(R?16:15),an=P(R?28:27),kn=P(R?26:25),el=P(R?14:13);
    rrect(g,110,270,640,640,24,'rgba(255,255,255,.07)','rgba(205,235,255,.25)');
    const foot=[an[0]+10,an[1]+10];
    const k1=ease(seg(t,p.marks.a,p.marks.a+.8)),k2=ease(seg(t,p.marks.a+4,p.marks.a+4.8)),k3=ease(seg(t,p.marks.a+8,p.marks.a+8.8));
    g.save();g.beginPath();g.rect(110,270,640,640);g.clip();
    line(g,hp[0],hp[1],kn[0],kn[1],'rgba(255,255,255,.35)',10);line(g,kn[0],kn[1],an[0],an[1],'rgba(255,255,255,.35)',10);
    g.globalAlpha=k1;line(g,foot[0],foot[1],hp[0],hp[1],C.legs,14);circle(g,foot[0],foot[1],17,'#fff',C.legs,6);g.globalAlpha=1;
    g.globalAlpha=k2;line(g,hp[0],hp[1],sh[0],sh[1],C.trunk,14);g.globalAlpha=1;
    g.globalAlpha=k3;line(g,sh[0],sh[1],el[0],el[1],C.arms,14);line(g,el[0],el[1],wr[0],wr[1],C.arms,14);g.globalAlpha=1;
    [hp,sh,wr,el].forEach(q=>circle(g,q[0],q[1],12,C.accent,C.navy,3));g.restore();
    text(g,'Benen, rug en armen samen: het handvat',130,300+0,{size:0});text(g,'voetenbord → heup',130,950,{size:30,color:C.light,alpha:k1});text(g,'heup → schouder',130,990,{size:30,color:C.light,alpha:k2});text(g,'schouder → pols',130,1030,{size:30,color:C.light,alpha:k3});
    // curves: één haal (data van de kern)
    const c0=Math.round(p.t0*30),c1=Math.round(p.t1*30);const bx=810,bw=1000;
    const rows=[['Benen',d.legs,C.legs,k1,300],['Rug',d.trunk,C.trunk,k2,300+190],['Armen',d.arms,C.arms,k3,300+380]];
    const sum=ease(seg(t,p.marks.a+11.5,p.marks.a+12.5));
    rows.forEach(([name,arr,col,k,y])=>{rrect(g,bx,y,bw,170,18,'#F6F9FC');text(g,name,bx+20,y+38,{size:30,weight:650,color:col});
      const pts=[];for(let i=c0;i<=c1;i++){const v=arr[i];pts.push(v==null?null:[bx+30+(bw-60)*(i-c0)/(c1-c0),y+110-v*14])}
      g.save();g.globalAlpha=ease(seg(t,.5,1.5))*.28;poly(g,pts,col,4);g.restore();
      const n=Math.floor(pts.length*k);g.save();g.globalAlpha=k>0?1:0;poly(g,pts.slice(0,n),col,5);g.restore();line(g,bx+30,y+110,bx+bw-30,y+110,C.line,2)});
    rrect(g,bx,300+570,bw,200,18,'#F6F9FC');text(g,'Handvat = benen + rug + armen',bx+20,300+570+40,{size:30,weight:650,color:C.handle});
    const pts=[];for(let i=c0;i<=c1;i++){const v=d.handle[i];pts.push(v==null?null:[bx+30+(bw-60)*(i-c0)/(c1-c0),300+570+150-v*14])}
    g.save();g.globalAlpha=ease(seg(t,.5,1.5))*.28;poly(g,pts,C.handle,5);g.restore();g.save();poly(g,pts.slice(0,Math.floor(pts.length*sum)),C.handle,6);g.restore();line(g,bx+30,300+570+150,bx+bw-30,300+570+150,C.line,2);
  }};

// ---------- 4.1 / 4.17: stroomschema ----------
const FLOW=[['Video','beeld voor beeld'],['Skelet','33 punten per beeld'],['Haal','inpik en uitpik'],['Snelheden','benen, rug, armen'],['Cijfers','kentallen en O-diagram']];
SCENES.stroom={
  init:async()=>({merk:await loadImg('merk.svg')}),
  draw(g,t,p,d,st){
    bgNavy(g);const outro=p.mode==='outro';
    if(!outro){text(g,'Onder de motorkap',960,300,{size:112,weight:650,color:C.white,align:'center',alpha:ease(seg(t,.2,1.2))});text(g,'Hoe Roei-coach van video naar cijfers komt',960,380,{size:48,color:C.light,align:'center',alpha:ease(seg(t,.8,1.8))});}
    else text(g,'Een schatting uit video, met controles',960,300,{size:76,weight:650,color:C.white,align:'center',alpha:ease(seg(t,.2,1))});
    const w=300,gap=48,x0=(1920-(5*w+4*gap))/2,y=outro?460:520;
    FLOW.forEach(([a,b],i)=>{const t0=outro?.6+i*.5:2.2+i*(p.step||1.2);const k=ease(seg(t,t0,t0+.7));const x=x0+i*(w+gap);
      g.save();g.globalAlpha=k;g.translate(0,(1-k)*24);rrect(g,x,y,w,210,26,outro?C.primary:'rgba(255,255,255,.1)',outro?C.accent:'rgba(205,235,255,.55)',3);
      circle(g,x+46,y+52,26,C.accent);text(g,String(i+1),x+46,y+63,{size:32,weight:700,color:C.navy,align:'center'});
      text(g,a,x+30,y+132,{size:48,weight:650,color:C.white});text(g,b,x+30,y+176,{size:28,color:C.light});g.restore();
      if(i<4){const k2=ease(seg(t,t0+.4,t0+1));g.save();g.globalAlpha=k2;line(g,x+w+8,y+105,x+w+gap-8,y+105,C.accent,5);poly(g,[[x+w+gap-22,y+93],[x+w+gap-8,y+105],[x+w+gap-22,y+117]],C.accent,5);g.restore()}});
    if(outro){const k=ease(seg(t,3.5,4.3));text(g,'Meer weten? roei-coach.nl',960,880,{size:76,weight:650,color:C.accent,align:'center',alpha:k});
      text(g,'Goed genoeg voor het gesprek met je roeier, geen meetinstrument',960,960,{size:38,color:C.light,align:'center',alpha:k})}
  }};

// ---------- 4.8: de boot als referentie (schematisch) ----------
SCENES.boot={
  draw(g,t,p){
    bgNavy(g);heading(g,'De boot als vast punt','Het voetenbord zit vast in de boot',1);
    const x0=150,y0=290,w=1620,h=620;rrect(g,x0,y0,w,h,26,'#0f4a7a');
    // achtergrond schuift (oever) om camera/boot-beweging te laten zien
    g.save();g.beginPath();g.roundRect(x0,y0,w,h,26);g.clip();
    const sc=-((t*120)%240);g.fillStyle='#2f7a45';g.fillRect(x0,y0,w,150);
    for(let i=-1;i<9;i++){const bx=x0+sc+i*240;g.fillStyle='#3d9457';g.beginPath();g.moveTo(bx,y0+150);g.lineTo(bx+40,y0+60);g.lineTo(bx+80,y0+150);g.fill()}
    g.fillStyle='#1c6aa5';g.fillRect(x0,y0+150,w,h-150);
    for(let i=0;i<14;i++){const rx=x0+((i*170+t*-60)%w+w)%w;line(g,rx,y0+230+(i%4)*70,rx+60,y0+230+(i%4)*70,'rgba(255,255,255,.25)',3)}
    // boot
    const by=y0+400,bx=x0+250,bw=1100;g.fillStyle='#fff';g.beginPath();g.moveTo(bx,by);g.lineTo(bx+bw,by);g.lineTo(bx+bw-60,by+50);g.lineTo(bx+50,by+50);g.closePath();g.fill();
    // roeier (vereenvoudigd) schuift heen en weer langs de rail
    const sl=.5+.5*Math.sin(t*2.4);const hx=bx+620-sl*170;
    line(g,bx+760,by-14,bx+780,by-14,'#888',6);line(g,hx,by-14,hx+80,by-14,'#888',0);
    const foot=[bx+800,by-6];line(g,hx,by-90,hx-30+(1-sl)*40,by-190,'#F2994A',22);line(g,hx,by-90,foot[0]-10,foot[1]-80,'#2F80ED',20);line(g,foot[0]-10,foot[1]-80,foot[0],foot[1],'#2F80ED',20);circle(g,hx-30+(1-sl)*40,by-205,26,'#cfd8e3');
    g.restore();
    // volgpuntjes op de romp
    const k=ease(seg(t,p.marks.dots,p.marks.dots+1));
    [0,1,2,3,4,5,6,7].forEach(i=>{const px=bx+90+i*130,py=by+22;g.save();g.globalAlpha=k;line(g,px-12,py,px+12,py,C.accent,5);line(g,px,py-12,px,py+12,C.accent,5);circle(g,px,py,6,'#fff');g.restore()});
    const k2=ease(seg(t,p.marks.foot,p.marks.foot+.8));g.save();g.globalAlpha=k2;circle(g,foot[0],foot[1]-3,16,'#2F80ED','#fff',5);rrect(g,foot[0]-150,by+78,300,56,28,C.primary);text(g,'voetenbord',foot[0],by+116,{size:34,weight:650,color:'#fff',align:'center'});g.restore();
    text(g,'puntjes op de romp volgen de boot',bx+90,by+112,{size:34,weight:600,color:C.light,alpha:k});
    const k3=ease(seg(t,p.marks.fall,p.marks.fall+1));if(k3>0){g.save();g.globalAlpha=k3;rrect(g,x0+30,y0+h-110,w-60,80,40,'rgba(11,42,74,.88)','#FFD166',3);
      text(g,'Lukt volgen niet: terugval op het heupgemiddelde (benadering)',960,y0+h-56,{size:38,weight:600,color:'#FFD166',align:'center'});g.restore()}
  }};

// ---------- 4.13: klokken ----------
SCENES.klokken={
  draw(g,t,p){
    bgNavy(g);heading(g,'Drie klokken','Ergometer, telefoon en camera',1);
    const rows=[['Ergometer (PM5)',330,.62],['Telefoon',570,.25],['Video',810,0]];
    const align=ease(seg(t,p.marks.align,p.marks.align+2.5));
    rows.forEach(([name,y,off],i)=>{const k=ease(seg(t,.2+i*.4,.9+i*.4));g.save();g.globalAlpha=k;rrect(g,150,y-80,1620,200,22,'rgba(255,255,255,.08)','rgba(205,235,255,.35)');text(g,name,180,y-26,{size:36,weight:650,color:C.white});
      const sh=off*(1-align)*300;for(let j=0;j<14;j++){const x=480+j*95+sh;line(g,x,y+34,x,y+78,'rgba(205,235,255,.45)',3)}
      for(let j=0;j<5;j++){const x=520+j*220+sh;circle(g,x,y+56,14,C.ok,'#fff',3)}
      g.restore()});
    // koppeling: stippellijnen door de drie inpikken zodra de klokken zijn omgerekend
    const lk=ease(seg(t,p.marks.align+1.5,p.marks.align+3));
    if(lk>0){g.save();g.globalAlpha=lk;for(let j=0;j<5;j++){const x=520+j*220;line(g,x,330+56,x,810+56,C.accent,3,[10,8])}g.restore();
      text(g,'zelfde inpik, omgerekend naar videotijd',1760,236,{size:32,weight:600,color:C.accent,align:'right',alpha:lk})}
    const kc=ease(seg(t,p.marks.curve,p.marks.curve+.8));
    if(kc>0){g.save();g.globalAlpha=kc;
      for(let j=0;j<4;j++){const x=520+j*220;const pts=[];for(let u=0;u<=40;u++){const s2=u/40;pts.push([x+s2*190,330+10-Math.sin(Math.PI*s2)*56])}poly(g,pts,C.accent,5)}
      text(g,'krachtcurve per haal',1760,306,{size:30,color:C.light,align:'right'});g.restore()}
    const kt=ease(seg(t,p.marks.slider,p.marks.slider+.8));
    g.save();g.globalAlpha=kt;rrect(g,150,960,1620,86,43,'rgba(255,255,255,.1)','rgba(205,235,255,.4)');text(g,'Staat het toch iets scheef? Stel het bij met de schuif in de speler',960,1016,{size:38,weight:500,color:C.white,align:'center'});g.restore();
    text(g,'demo-data',1770,120,{size:30,color:C.light,align:'right'});
  }};

// ---------- 4.14: WaterRower, per haal ----------
SCENES.waterrower={
  draw(g,t,p){
    bgNavy(g);heading(g,'WaterRower','Een melding na elke haal',1);
    const y1=420,y2=700;rrect(g,150,y1-80,1620,300,22,'rgba(255,255,255,.08)','rgba(205,235,255,.3)');rrect(g,150,y2-80,1620,300,22,'rgba(255,255,255,.08)','rgba(205,235,255,.3)');
    text(g,'Video: inpik van elke haal',180,y1-30,{size:34,weight:650,color:C.white});text(g,'WaterRower: melding per haal',180,y2-30,{size:34,weight:650,color:C.white});
    for(let j=0;j<6;j++){const x=420+j*230;const k=ease(seg(t,.8+j*.5,1.3+j*.5));g.save();g.globalAlpha=k;circle(g,x,y1+60,16,C.ok,'#fff',3);
      const k2=ease(seg(t,1.4+j*.5,1.9+j*.5));g.globalAlpha=k2;rrect(g,x+34,y2+20,110,80,12,C.primary,C.accent,3);text(g,'W',x+89,y2+72,{size:38,weight:700,color:'#fff',align:'center'});line(g,x,y1+78,x+89,y2+20,'rgba(92,200,255,.5)',3,[8,8]);g.restore()}
    const kb=ease(seg(t,p.marks.br,p.marks.br+.8));g.save();g.globalAlpha=kb;
    const xa=420+230*2,xb=xa+34+110;line(g,xa,y2+150,xb,y2+150,'#FFD166',6);line(g,xa,y2+134,xa,y2+166,'#FFD166',4);line(g,xb,y2+134,xb,y2+166,'#FFD166',4);text(g,'ongeveer 1 s',(xa+xb)/2,y2+200,{size:40,weight:650,color:'#FFD166',align:'center'});g.restore();
    text(g,'koppeling per haal: minder precies dan bij de PM5',960,1010,{size:40,color:C.light,align:'center',alpha:ease(seg(t,p.marks.br+1,p.marks.br+2))});
    text(g,'demo-data',1770,300,{size:30,color:C.light,align:'right'});
  }};

// ---------- 4.15: privacy ----------
SCENES.privacy={
  draw(g,t,p){
    bgNavy(g);heading(g,'Je video blijft van jou','De app mag niet naar internet',1);
    const k=ease(seg(t,.6,1.6));g.save();g.globalAlpha=k;
    rrect(g,640,260,300,640,44,'#05121f','#cdebff',5);rrect(g,662,300,256,560,18,'#0f4a7a');
    // inhoud: video, skelet, cijfers
    g.fillStyle='#2f7a45';g.fillRect(662,430,256,150);g.fillStyle='#1c6aa5';g.fillRect(662,580,256,100);
    skeleton(g,(()=>{const q=[];q[12]=[790,470];q[14]=[830,520];q[16]=[870,500];q[24]=[780,540];q[26]=[830,560];q[28]=[800,610];return q})(),{side:'right',w:5,joint:7});
    text(g,'27 spm',690,760,{size:40,weight:650,color:'#fff'});text(g,'11 halen',690,810,{size:30,color:C.light});g.restore();
    // wolk met streep
    const k2=ease(seg(t,p.marks.cloud,p.marks.cloud+.8));g.save();g.globalAlpha=k2;
    g.fillStyle='rgba(205,235,255,.25)';g.beginPath();g.arc(1310,420,70,0,7);g.arc(1390,390,90,0,7);g.arc(1480,430,70,0,7);g.rect(1310,420,170,70);g.fill();
    line(g,1260,520,1530,300,C.bad,16);text(g,'geen internet',1400,590,{size:44,weight:650,color:C.white,align:'center'});
    line(g,960,520,1250,420,C.bad,0);g.restore();
    const k3=ease(seg(t,p.marks.ble,p.marks.ble+.8));g.save();g.globalAlpha=k3;
    rrect(g,1260,700,300,150,26,'rgba(255,255,255,.1)','rgba(205,235,255,.5)');text(g,'ergometer',1410,790,{size:40,weight:600,color:C.white,align:'center'});
    line(g,950,780,1250,780,C.accent,6,[14,10]);circle(g,1100,780,30,C.primary,C.accent,4);text(g,'B',1100,792,{size:34,weight:700,color:'#fff',align:'center'});
    text(g,'Bluetooth: alleen om de ergometer te lezen',1250,900,{size:34,color:C.light,align:'center'});g.restore();
    const k4=ease(seg(t,p.marks.share,p.marks.share+.8));text(g,'Alleen weg als jij het deelt',960,1010,{size:46,weight:650,color:C.accent,align:'center',alpha:k4});
  }};

// ---------- 4.16: rapport met stilstaande beelden ----------
SCENES.pdfnote={
  draw(g,t,p){
    bgNavy(g);heading(g,'Let op bij het delen','Rapport van een ergometer-sessie',1);
    const k=ease(seg(t,.4,1.2));g.save();g.globalAlpha=k;rrect(g,330,270,1260,520,28,'#F6F9FC');
    text(g,'Dit staat in het rapport',380,350,{size:44,weight:650,color:C.navy});
    const rows=[['Video-stills van de roeier','niet vervaagd: maak ze eerst onscherp',p.marks.a],['Ergometerdata','vermogen, tempo, krachtcurve',p.marks.a+1.2],['De naam van de roeier','als je die hebt ingevuld',p.marks.a+2.4]];
    g.restore();
    rows.forEach(([a,b,t0],i)=>{const kk=ease(seg(t,t0,t0+.7));const y=400+i*128;g.save();g.globalAlpha=kk;
      rrect(g,380,y,1160,106,20,'#fff',C.line);circle(g,440,y+53,24,i===0?'#FFD166':C.accent);text(g,String(i+1),440,y+64,{size:32,weight:700,color:C.navy,align:'center'});
      text(g,a,490,y+48,{size:40,weight:650,color:C.text});text(g,b,490,y+88,{size:30,color:i===0?'#B07F00':C.muted,weight:i===0?650:400});g.restore()});
    text(g,'Deel het alleen met mensen die de roeier mogen zien',960,930,{size:46,weight:600,color:C.light,align:'center',alpha:ease(seg(t,p.marks.b,p.marks.b+1))});
  }};
