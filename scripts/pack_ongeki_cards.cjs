// node scripts/pack_ongeki_cards.cjs <extract_ongeki_cards.py output>
// Requires @napi-rs/canvas. Store only the areas behind the printed labels.
// Offsets point to four (x, y, WebP byte count, WebP) records per card.
// Coordinates include the texture's 24 x 21 margin.
const fs = require('node:fs')
const {createCanvas, loadImage, Path2D} = require('@napi-rs/canvas')
const dir = process.argv[2]
const cards = JSON.parse(fs.readFileSync(dir + '/cards.json'))
const main = 'android/app/src/main'
const dest = main + '/assets/ongeki/cards.pack'
const sprite = (name, source) => {
    const folder = 'ios/rhymes/Assets.xcassets/' + name + '.imageset'
    fs.mkdirSync(folder, {recursive: true})
    for (const path of [folder, main + '/res/drawable-nodpi']) {
        fs.copyFileSync(dir + '/' + source + '.png', path + '/' + name + '.png')
    }
    const json = fs.readFileSync('ios/rhymes/Assets.xcassets/og_bloom.imageset/Contents.json', 'utf8')
    fs.writeFileSync(folder + '/Contents.json', json.replace('og_bloom.png', name + '.png'))
}
sprite('og_bloom', 'UI_CMN_PrintMark_02_tyoukaika')
sprite('og_kaika', 'UI_CMN_PrintMark_01_kaika')
for (const attr of ['Fire','Leaf','Aqua']) sprite('og_' + attr.toLowerCase(), 'UI_CMN_AttributeIcon_' + attr)

const canvas = createCanvas(768,1052)
const ctx = canvas.getContext('2d')
const cardCanvas = createCanvas(768,1052)
const front = cardCanvas.getContext('2d')
const delta = (x,y,w,h) => {
    const a = front.getImageData(x,y,w,h).data, b = ctx.getImageData(x,y,w,h).data
    let l = w, t = h, r = 0, d = 0
    for (let j=0; j<h; j++) for (let i=0; i<w; i++) {
        const p = (j*w+i)*4
        if (Math.max(Math.abs(a[p]-b[p]),Math.abs(a[p+1]-b[p+1]),Math.abs(a[p+2]-b[p+2])) < 44) continue
        l=Math.min(i,l); t=Math.min(j,t); r=Math.max(i+1,r); d=Math.max(j+1,d)
    }
    if (l >= r) return null
    return [x+l-5,y+t-5,r-l+10,d-t+10]
}

// Attribute and rarity overlap. Follow the leading contour of the letter so
// the original lettering can remain visible even with the element hidden.
function attributeMask(rare) {
    const edge = rare === 'N' ? 'L124 40V115H144' : rare === 'R' ? 'L125 33V134H145'
        : rare === 'SR+' ? 'L138 38Q107 77 144 89L121 94Q120 119 143 134'
        : rare === 'SR' ? 'L139 38Q111 67 148 91L125 95Q126 120 144 133'
        : 'L140 38Q112 65 148 92L125 95Q126 121 146 134'
    return new Path2D('M24 20H163L155 23' + edge + 'L157 157H24Z')
}

function region(rect,mask) {
    const header = Buffer.alloc(8)
    if (!rect) return header
    const [x,y,w,h] = rect
    const patch = createCanvas(w,h)
    const p = patch.getContext('2d')
    p.translate(-x,-y)
    if (mask) p.clip(mask)
    p.drawImage(canvas,0,0)
    const data = patch.toBuffer('image/webp',76)
    header.writeUInt16LE(x); header.writeUInt16LE(y,2); header.writeUInt32LE(data.length,4)
    return Buffer.concat([header,data])
}

async function encode(card) {
    const {id,rare} = card
    const [full,clean] = await Promise.all(['ui_card_'+id,'ui_card_chara_'+id+'_p'].map(k => loadImage(dir+'/'+k+'.png')))
    if (full.width !== 768 || full.height !== 1052 || clean.width !== full.width || clean.height !== full.height) return null
    front.clearRect(0,0,768,1052); front.drawImage(full,0,0)
    ctx.clearRect(0,0,768,1052)
    ctx.drawImage(clean,0,0)
    // _p may be only a character cutout. Require a complete illustration
    // inside the card margins, allowing minor alpha quantization.
    const pixels = ctx.getImageData(24,21,720,1010).data
    for (let i=3; i<pixels.length; i+=4) if (pixels[i] < 230) return null
    const corner = rare === 'SSR' ? [24,21,306,140] : [24,21,514,180]
    // SR has a diagonal gold ribbon. Skip the unchanged illustration below it.
    const clip = rare === 'SR' ? new Path2D('M24 21H538V37L264 115V148H137L24 178Z') : null
    const emblem = delta(538,26,201,126)
    if (emblem && emblem[0] < 540) {
        emblem[2] += emblem[0] - 490
        emblem[0] = 490
    }
    const title = region(delta(31,625,700,202))
    return Buffer.concat([region(corner,clip),region([24,21,140,140],attributeMask(rare)),region(emblem),title])
}

async function pack() {
    const index = Buffer.alloc(4*10000)
    const stream = fs.openSync(dest+'.tmp','w')
    fs.writeSync(stream,index)
    let pos = index.length, included = 0
    for (const card of cards) {
        const data = await encode(card)
        if (!data) continue
        included++
        index.writeUInt32LE(pos,(card.id-100000)*4)
        pos += fs.writeSync(stream,data)
    }
    fs.writeSync(stream,index,0,index.length,0)
    fs.closeSync(stream)
    fs.renameSync(dest+'.tmp',dest)
    console.log(included, 'cards,',pos,'bytes')
}
pack().catch(error => { console.error(error); process.exitCode=1 })
