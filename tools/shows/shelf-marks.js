// Original Shows mastheads. Same offline authoring dependencies as press.js.
// All coordinates are in dp at the default size. Ship only the transparent WebPs.
const { createCanvas, Path2D, GlobalFonts } = require('@napi-rs/canvas');
const sharp = require('sharp');
const fs = require('node:fs');
for (const [name, file] of Object.entries({
  bold:'truetype/open-sans/OpenSans-ExtraBold.ttf',
  tall:'truetype/open-sans/OpenSans-CondBold.ttf',
  script:'opentype/urw-base35/Z003-MediumItalic.otf'
})) if (!GlobalFonts.registerFromPath('/usr/share/fonts/'+file,'zc'+name)) throw Error(file);

const ink = '#080a12', white = '#fafbff', cyan = '#16ddff', gold = '#ffbe28';
const scale=3, height=34;
let g;
function shape(data, color, edge=ink, weight=1) {
  const path = new Path2D(data);
  if (weight) { g.strokeStyle=edge; g.lineWidth=2*weight; g.stroke(path); }
  g.fillStyle=color; g.fill(path,'evenodd');
}
function shine(...colors) {
  const grad=g.createLinearGradient(0,6,0,28);
  colors.forEach((color,i)=>grad.addColorStop(i/(colors.length-1),color));
  return grad;
}
// Set the visible ink, not the em box, against the common baseline.
function type(text,x,y,w,h,fill,face='bold',rake=.16,edge=ink,weight=1,thicken=0) {
  g.save();
  g.font='100px zc'+face;
  const m=g.measureText(text), a=w/(m.actualBoundingBoxLeft+m.actualBoundingBoxRight);
  const b=h/(m.actualBoundingBoxAscent+m.actualBoundingBoxDescent);
  g.translate(x,y+h); g.transform(a,0,-rake*b,b,0,0);
  const draw=(c,n)=>{g.lineWidth=n*2/a; g.strokeStyle=c; g.strokeText(text,m.actualBoundingBoxLeft,-m.actualBoundingBoxDescent)};
  if(weight) draw(edge,weight+thicken);
  if(thicken) draw(fill,thicken);
  if (Array.isArray(fill)) {
    const grad=g.createLinearGradient(0,-h/b,0,0);
    fill.forEach((c,i)=>grad.addColorStop(i/(fill.length-1),c));
    fill=grad;
  }
  g.fillStyle=fill; g.fillText(text,m.actualBoundingBoxLeft,-m.actualBoundingBoxDescent);
  g.restore();
}
// A small slanted cut and a consistent condensed descriptor keep the rows scannable.
function label(x,text,accent) {
  g.save(); g.translate(x,0);
  shape('M0 27 L5 9 H8 L3 27Z',accent);
  const w={SHOWS:44,SERIES:43,CATEGORIES:83}[text];
  type(text,11,12,w,13,'#e5eaf3','tall',.13);
  g.restore();
}
function crazy(labelText) {
  const amber=['#fff2a0','#ffcc22','#ffad00'];
  type('CRAZY',3,7,69,21,amber,'bold',.19,'#341809',1.25);
  type('SHIT',73,7,49,21,white,'bold',.19);
  shape('M2 30 L73 29 L49 32 L1 32Z',gold,ink,.65);
  shape('M74 5 L96 2 H126 L125 5Z',gold,ink,.65);
  label(130,labelText,gold);
}
const designs={
  continue() {
    shape('M5 5 H10 L9 9 Q19 2 27 12 Q31 19 25 26 Q18 34 8 27 L10 24 Q21 31 25 20 Q28 9 15 10 L12 12 L16 14 L5 15Z',cyan);
    shape('M13 14 L21 18 L13 23Z',white,ink,.6);
    type('CONTINUE',32,8,91,19,white);
    type('WATCHING',127,8,96,19,['#a1faff',cyan,'#00a6ff']);
  },
  crazyshit_shows(){crazy('SHOWS')},
  crazyshit_categories(){crazy('CATEGORIES')},
  efukt(){
    type('EFUKT',3,5,83,24,white,'bold',.21,ink,1.4,.16);
    shape('M2 30 H84 L40 32 H1Z','#ff3048',ink,.6);
    label(96,'SERIES','#ff3145');
  },
  kaotic(){
    type('KA',3,7,35,20,white,'bold',.03);
    type('TIC',63,7,37,20,white,'bold',.03);
    // A machined ring takes the place of the O.
    g.save(); g.translate(51,17); g.rotate(.28);
    for(let i=0;i<8;i++){
      shape('M-3 -9 L-2 -15 H2 L3 -9Z',white,ink,.8);
      g.rotate(Math.PI/4);
    }
    shape('M0 -11 A11 11 0 1 1 0 11 A11 11 0 1 1 0 -11Z',white,ink,0);
    shape('M0 -6 A6 6 0 1 1 0 6 A6 6 0 1 1 0 -6Z',ink,ink,0);
    g.restore();
    label(106,'CATEGORIES','#ff6730');
  },
  baddiehub(){
    // Drawn horns and a small angular profile beside the script.
    shape('M16 11 Q12 1 2 2 Q8 4 10 12 L3 10 Q4 15 10 16 L9 22 L13 31 L15 25 L20 28 L25 25 L20 15 L23 9 L18 11 Q16 2 9 2 Q14 5 16 11Z',shine('#ffe9c0','#ffc475','#cc6f2f'));
    shape('M12 13 L18 15 L15 17Z M12 20 L15 24 L13 24Z M21 23 L24 24 L22 25Z',ink,ink,0);
    type('BaddieHub',29,5,108,25,white,'script',-.08,ink,1.1,.68);
    label(145,'CATEGORIES','#ffb664');
  },
  xmegadrive(){
    shape('M3 3 L12 5 L18 13 L27 3 H34 L22 17 L30 31 L21 29 L16 21 L7 31 H2 L13 17Z',
      shine('#ffb1a4','#ff292e','#c70c22'),'#580c13',.9);
    type('MEGA',33,8,58,19,white,'bold',.2);
    type('DRIVE',94,8,62,19,['#ffffff','#e0e8fb','#8e9bb2'],'bold',.2);
    shape('M162 27 L166 8 H170 L166 27Z M169 27 L173 8 H175 L171 27Z','#ff3341');
  }
};
async function main(){
  const dir='app/src/main/res/drawable-nodpi';
  for(const [name,draw] of Object.entries(designs)){
    const canvas=createCanvas(264*scale,height*scale);
    g=canvas.getContext('2d');
    g.scale(scale,scale); g.lineJoin='round'; draw();
    const src=canvas.toBuffer('image/png');
    const pixels=g.getImageData(0,0,canvas.width,canvas.height).data;
    let right=0;
    for(let i=3;i<pixels.length;i+=4) if(pixels[i]) {
      const x=(i>>2)%canvas.width, y=Math.floor((i>>2)/canvas.width);
      if(!x || !y || y>=canvas.height-1) throw Error('Clipped '+name);
      right=Math.max(right,x);
    }
    const width=Math.ceil(right/scale+1)*scale;
    const file=dir+'/shelf_'+name+'.webp';
    await sharp(src).extract({left:0,top:0,width,height:canvas.height})
      .webp({lossless:true,effort:5}).toFile(file);
    console.log(file,width/scale,fs.statSync(file).size);
  }
}
main().catch(e=>{console.error(e);process.exitCode=1});
