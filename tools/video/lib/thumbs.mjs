// YouTube-thumbnails (1280x720 JPG): frame uit de al geblurde eind-MP4 + korte titel in huisstijl A (Ubuntu Sans, marine/accentblauw, merkteken).
// Gebruik: node tools/video/build.mjs thumbs   (schrijft naar tools/video/out/youtube/<nr>-<slug>/thumbnail.jpg)
import { mkdirSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { ffmpeg, outDir } from './util.mjs'
import { openBrowser, closeBrowser, animDir } from './render.mjs'
import { SLUG } from './plan.mjs'

// kind 'full': frame vult het hele vlak (roeibeeld); 'crop': uitsnede [x,y,w,h] uit het 1920x1080-frame, rechts op marine
export const THUMBS = {
  'video-1': { t: 3, kind: 'full', shift: 200, title: 'Roeitechniek met je telefoon' },
  'video-2': { t: 64, kind: 'crop', crop: [1090, 20, 540, 1040], phone: true, title: 'Opname analyseren' },
  'video-3': { t: 52, kind: 'crop', crop: [70, 180, 1210, 870], title: 'Het O‑diagram lezen' },
  'video-4': { t: 36, kind: 'full', shift: 160, crop: [0, 150, 1920, 930], title: 'Onder de motorkap' },
}

const html = (cfg, frame) => `<!doctype html><meta charset="utf-8"><style>
*{box-sizing:border-box;margin:0}html,body{width:1280px;height:720px;overflow:hidden;font-family:'Ubuntu Sans','Ubuntu',sans-serif}
#bg{position:absolute;inset:0;background:radial-gradient(900px 600px at 78% 40%,#124a80 0%,#0B2A4A 62%,#08203a 100%)}
#img{position:absolute;background:url(${frame}) no-repeat}
.full #img{top:0;bottom:0;left:${cfg.shift ?? 0}px;width:1900px;background-size:auto 720px;background-position:left center;-webkit-mask-image:linear-gradient(90deg,transparent,#000 360px)}
.crop #img{right:${cfg.phone ? 170 : 30}px;top:${cfg.phone ? 20 : 80}px;height:${cfg.phone ? 680 : 560}px;width:${Math.round((cfg.phone ? 680 : 560) * cfg.crop?.[2] / cfg.crop?.[3]) || 0}px;background-size:100% 100%;${cfg.phone ? '-webkit-mask-image:linear-gradient(90deg,transparent,#000 14%,#000 86%,transparent),linear-gradient(180deg,transparent,#000 6%,#000 94%,transparent);-webkit-mask-composite:source-in;mask-composite:intersect' : 'border-radius:18px;box-shadow:0 24px 60px rgba(0,0,0,.55)'}}
.full #shade{position:absolute;inset:0;background:linear-gradient(90deg,rgba(8,32,58,.95) 0%,rgba(8,32,58,.85) 32%,rgba(8,32,58,0) 58%)}
#brand{position:absolute;left:56px;top:44px;display:flex;align-items:center;gap:14px;color:#fff;font-weight:600;font-size:30px}
#brand img{width:56px;height:56px}
.brandright #brand{left:auto;right:56px;top:auto;bottom:56px}
#t{position:absolute;left:56px;width:${cfg.kind === 'crop' ? 400 : 540}px;color:#fff;font-weight:700;font-size:${cfg.kind === 'crop' ? 70 : 78}px;line-height:1.02;letter-spacing:-1px;text-shadow:0 3px 18px rgba(0,0,0,.45)}
#t:after{content:"";display:block;width:120px;height:9px;border-radius:5px;background:#5CC8FF;margin-top:26px}
.crop #t{top:210px}.full #t{top:200px}
</style><body class="${cfg.kind} ${cfg.pos ?? ''} ${cfg.brand ? 'brand' + cfg.brand : ''}"><div id="bg"></div><div id="img"></div><div id="shade"></div>
<div id="brand"><img src="merk.svg">Roei-coach</div><div id="t">${cfg.title}</div></body>`

export async function thumbs() {
  const b = await openBrowser()
  const work = resolve(outDir, 'work/thumbs')
  mkdirSync(work, { recursive: true })
  for (const [k, cfg] of Object.entries(THUMBS)) {
    const nr = k.split('-')[1]
    const slug = SLUG[k]
    const dir = resolve(outDir, 'youtube', `${nr}-${slug}`)
    mkdirSync(dir, { recursive: true })
    const png = resolve(work, `${slug}-frame.png`)
    const vf = cfg.crop ? `crop=${cfg.crop[2]}:${cfg.crop[3]}:${cfg.crop[0]}:${cfg.crop[1]}` : 'null'
    await ffmpeg(['-ss', String(cfg.t), '-i', resolve(outDir, 'final', `${slug}.mp4`), '-frames:v', '1', '-vf', vf, png])
    writeFileSync(resolve(work, 'merk.svg'), (await import('node:fs')).readFileSync(resolve(animDir, 'merk.svg')))
    const page = resolve(work, `${slug}.html`)
    writeFileSync(page, html(cfg, `${slug}-frame.png`))
    const p = await b.newPage({ viewport: { width: 1280, height: 720 } })
    await p.goto('file://' + page)
    await p.evaluate(() => document.fonts.ready)
    await p.waitForTimeout(300)
    const shot = resolve(work, `${slug}.png`)
    await p.screenshot({ path: shot, type: 'png' })
    await p.close()
    await ffmpeg(['-i', shot, '-q:v', '3', '-frames:v', '1', resolve(dir, 'thumbnail.jpg')])
    console.log(`thumbnail: ${dir}/thumbnail.jpg`)
  }
  await closeBrowser()
}
