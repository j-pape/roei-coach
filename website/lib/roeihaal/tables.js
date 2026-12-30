// Rows of the catch and recovery tables: the comparison logic of the original page, without DOM.
import{boats,recs,cats,hull}from'./model.js';

const dec=(x,n)=>x.toFixed(n).replace('.',',');
const cap=t=>t[0].toUpperCase()+t.slice(1);

export function tableRows(T,boatId,mode,cat,rec,m){ // m: rower mass; the metres compare rows of the same weight
  const X=T.table,ms=v=>dec(v,1)+' m/s';
  const b=boats.find(b=>b.id===boatId),e=hull(b,mode,'even',cat,false,m),p=hull(b,mode,rec,'op',false,m),gap=o=>{const d=2000*(o.mean/p.mean-1);return Math.abs(d)<.5?X.equal:Math.abs(d).toFixed(0)+' m '+(d<0?X.behind:X.ahead)};
  const catchRows=cats.map(x=>{const o=hull(b,mode,rec,x.id,false,m),first=[cap(T.cats[x.id])+(x.d?' ('+dec(x.d,2)+' s)':x.id==='trap'?' '+X.missedPart:''),dec(o.v[0],2)+' m/s'];
    return{id:x.id,on:x.id===cat,cells:first.concat(x.id==='trap'?[X.notApplicable,gap(o)]:x.d?[gap(o),gap(hull(b,mode,rec,x.id,true,m))]:[X.reference,X.reference])}});
  const recoveryRows=recs.map(r=>{const o=hull(b,mode,r.id,cat,false,m),d=2000*(o.mean/e.mean-1);
    return{id:r.id,on:r.id===rec,cells:[T.recs[r.id].name,dec(o.min,1)+' '+X.to+' '+ms(o.max),ms(o.slide),r.id==='even'?X.reference:Math.abs(d)<.5?X.equal:Math.abs(d).toFixed(0)+' m '+(d<0?X.behind:X.ahead)]}});
  return{catchRows,recoveryRows}}
