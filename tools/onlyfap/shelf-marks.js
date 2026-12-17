// Run from the repo root with the same offline authoring tools as tools/shows/shelf-marks.js.
// All coordinates are in dp at default text scale. Only the transparent WebPs ship.
const {createCanvas, Path2D, GlobalFonts} = require('@napi-rs/canvas');
const sharp = require('sharp');
for (const [name,file] of Object.entries({
  heavy: 'truetype/open-sans/OpenSans-ExtraBold.ttf',
  italic: 'truetype/open-sans/OpenSans-ExtraBoldItalic.ttf',
  script: 'opentype/urw-base35/Z003-MediumItalic.otf',
  serif: 'opentype/urw-base35/URWBookman-DemiItalic.otf',
})) if (!GlobalFonts.registerFromPath('/usr/share/fonts/' + file, 'of'+name)) throw Error(file);

const rose = ['#fff1fc','#ff84d6','#ff37a0'];
const violet = ['#fff6ff','#dfb0ff','#9e69ff'];
const pearl = ['#fffaff','#ecebff','#b4a7e5'];
const gold = ['#fff9d0','#ffe498','#ffa325','#ffda68'];
const fire = ['#ffed97','#ff933d','#ff4138'];
const ice = ['#d7fffe','#81eaff','#838bff'];
const scale = 3;
let g;

function ink(colors, top=6, bottom=28) {
  if (typeof colors === 'string') return colors;
  const gradient = g.createLinearGradient(0,top,0,bottom);
  colors.forEach((color,i) => gradient.addColorStop(i/(colors.length-1),color));
  return gradient;
}
function shape(d,color) {
  g.fillStyle=ink(color);
  g.fill(new Path2D(d),'evenodd');
}
function line(d,color,width) {
  g.lineWidth=width;
  g.strokeStyle=ink(color);
  g.stroke(new Path2D(d));
}
// Use the painted bounds including ascenders, descenders and script flourishes.
function letters(title,x,y,w,h,color,face='italic',stroke=0) {
  g.save();
  g.font='100px of'+face;
  const m=g.measureText(title);
  const height=m.actualBoundingBoxAscent+m.actualBoundingBoxDescent;
  const sx=w/(m.actualBoundingBoxLeft+m.actualBoundingBoxRight);
  g.translate(x,y);
  g.scale(sx,h/height);
  g.fillStyle=ink(color,0,height);
  if (stroke) {
    g.strokeStyle=g.fillStyle;
    g.lineWidth=stroke/sx;
    g.strokeText(title,m.actualBoundingBoxLeft,m.actualBoundingBoxAscent);
  }
  g.fillText(title,m.actualBoundingBoxLeft,m.actualBoundingBoxAscent);
  g.restore();
}
function sparkle(x,y,r,color) {
  g.save();
  g.translate(x,y);
  g.scale(r,r);
  shape('M0 -1 Q.12 -.12 .85 0 Q.12 .12 0 1 Q-.12 .12 -.85 0 Q-.12 -.12 0 -1Z',color);
  g.restore();
}
function compass() {
  line('M15 5 A12 12 0 1 1 15 29 A12 12 0 1 1 15 5',violet,2.1);
  shape('M22 10 L18 20 L8 24 L12 14Z',violet);
  shape('M22 10 L18 20 L12 14Z','#fffaff');
}
function stars() {
  shape('M12 4 Q13 15 23 17 Q13 18 12 30 Q11 18 1 17 Q11 15 12 4Z',
    ['#fffffd','#93fff9','#aaa7ff','#ff8ed9']);
  sparkle(23,8,5.2,'#ff9cef');
  sparkle(23,25,4,'#7fecff');
}
const designs = {
  favorite_creators() {
    const heart='M13 28 C-6 12 7 1 14 12 C25 -2 38 12 13 28Z';
    line(heart,'#ae116d',3.9);
    line(heart,rose,2.7);
    line(heart,'#fff1f9',.85);
    letters('Favorite Creators',31,6,155,21,rose,'script',1.1);
    shape('M45 31 Q103 24 182 28 Q104 27 45 31Z','#ff3aae');
  },
  discover() {
    compass();
    letters('Discover',33,7,101,20,violet);
  },
  new_creators() {
    stars();
    letters('New',33,8,53,18,ice);
    letters('Creators',91,8,100,18,['#fffffe','#eedaff','#ff93ec']);
  },
  hot() {
    shape('M14 2 Q14 7 8 12 Q5 15 5 20 L3 15 Q-1 30 14 31 Q31 30 24 11 L21 17 Q21 7 14 2Z',
      ['#ffaf24','#ff6431','#ff2955']);
    shape('M15 14 Q14 18 10 22 Q6 29 14 30 Q22 29 19 20 L17 23Z','#ffdd69');
    letters('HOT',32,6,62,22,fire);
  },
  popular() {
    shape('M2 10 L9 16 L15 6 L21 16 L28 10 L24 24 H6Z M7 26 H23 V28 H7Z',gold);
    shape('M15 15 L18 19 L15 22 L12 19Z','#aa550b');
    sparkle(15,5,3.6,'#fff9e9');
    letters('Popular',34,7,108,24,gold,'serif');
  },
  recently_viewed() {
    line('M4 14 A11.5 11.5 0 1 1 5 22 M2 9 L4 15 L10 13 M15 10 V17 L20 20',pearl,2.3);
    letters('Recently Viewed',33,7,165,23,pearl);
  },
  patreon() {
    shape('M14 4 A13 13 0 1 1 14 30 A13 13 0 1 1 14 4Z',['#ffa675','#ff5147']);
    shape('M9 9 H15 Q24 9 21 17 Q20 20 13 20 V25 H9Z M13 13 V17 Q18 17 18 15 Q18 13 13 13Z','#fff');
    letters('Patreon',33,8,89,18,['#fff8e2','#ffb391','#ff7669'],'heavy');
  },
  fanbox() {
    shape('M2 10 L14 4 L26 10 L14 16Z M2 12 L13 18 V30 L2 24Z M26 12 L15 18 V30 L26 24Z',ice);
    letters('Fanbox',33,7,86,20,ice,'heavy');
  },
  explore() {
    compass();
    letters('Explore',33,7,85,24,violet);
  },
};
for (const [mode,width] of Object.entries({Women:74,Men:43,Trans:56,Groups:71})) {
  const key=mode.toLowerCase();
  for (const [prefix,offset,icon,color] of [
    ['Featured',129,stars,rose], ['Explore',112,compass,violet],
    ['More',85,()=>line('M4 9 L12 17 L4 25 M14 9 L22 17 L14 25',ice,3.5),ice],
  ]) {
    designs[prefix.toLowerCase()+'_'+key]=()=>{
      icon();
      letters(prefix,33,8,offset-39,prefix==='Explore'?22:18,color);
      letters(mode,offset,8,width,mode==='Groups'?22:18,pearl);
    };
  }
}

async function main() {
  for (const [name,draw] of Object.entries(designs)) {
    const canvas=createCanvas(240*scale,34*scale);
    g=canvas.getContext('2d');
    g.scale(scale,scale);
    g.lineCap='round';
    g.lineJoin='round';
    draw();
    const {width,height}=canvas;
    const pixels=g.getImageData(0,0,width,height).data;
    let right=0;
    for(let i=3;i<pixels.length;i+=4) if (pixels[i]) {
      const x=(i>>2)%width, y=Math.floor((i>>2)/width);
      if(!x || !y || x===width-1 || y===height-1) throw Error('Clipped '+name);
      right=Math.max(right,x);
    }
    const file='app/src/main/res/drawable-nodpi/onlyfap_shelf_'+name+'.webp';
    await sharp(canvas.toBuffer('image/png'))
      .extract({left:0,top:0,width:Math.ceil(right/scale+1)*scale,height})
      .webp({lossless:true,effort:5}).toFile(file);
  }
}
main().catch(e=>{console.error(e);process.exitCode=1});
