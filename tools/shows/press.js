// Offline lettering press. No network, user images, or font files in the APK.
const fs = require('node:fs');
const { createCanvas, Path2D, GlobalFonts } = require('@napi-rs/canvas');
const sharp = require('sharp');
const catalog = require('./catalog.json');
const out = 'app/src/main/res/drawable-nodpi';
fs.mkdirSync(out, {recursive: true});
for (const [face, name] of Object.entries({
  heavy:'OpenSans-ExtraBold.ttf', narrow:'NimbusSansNarrow-Bold', slab:'URWBookman-Demi',
  book:'URWBookman-DemiItalic', serif:'C059-Bold', mono:'NimbusMonoPS-Bold', italic:'P052-BoldItalic'
})) {
  const path = name.endsWith('ttf') ? 'truetype/open-sans/'+name : 'opentype/urw-base35/'+name+'.otf';
  if (!GlobalFonts.registerFromPath('/usr/share/fonts/'+path, 'zc'+face)) throw Error(path);
}

// Drawn in cap units, independent of font metrics. Keep generous counters and open joins.
const masters = {
  fang: {
    W:'M0 0 L24 19 30 66 54 22 68 64 79 17 103 1 75 112 52 67 23 111Z',
    T:'M0 36 L9 7 32 13 48 0 60 12 99 6 90 33 65 33 44 111 36 88 40 33Z',
    F:'M0 110 L10 25 2 18 24 2 46 10 96 1 82 29 38 34 36 52 81 41 70 66 32 74 26 96Z'
  },
  comic: {
    F:'M7 95 Q1 50 4 11 Q7 1 76 3 Q92 3 84 24 L38 29 L37 44 Q85 33 71 60 L36 65 L33 94 Q28 105 7 95Z',
    U:'M4 8 Q16 -2 34 4 Q24 84 47 75 Q61 76 61 5 Q78 -5 92 7 Q95 104 44 100 Q-7 102 4 8Z',
    N:'M2 98 L5 6 Q14 -3 32 4 L60 53 L59 7 Q71 -2 85 4 L87 95 Q77 103 60 98 L30 51 L30 97 Q17 103 2 98Z',
    Y:'M0 11 Q5 -1 27 2 L48 39 L65 5 Q81 -4 95 8 L62 66 L60 96 Q48 104 28 96 L30 65Z'
  },
  block: {
    A:'M0 100 L16 0 H57 L74 100 H47 L45 80 H28 L26 100Z M30 60 H43 L37 19Z',
    B:'M0 100 V0 H58 L68 10 V39 L59 48 L70 58 V89 L59 100Z M26 18 V40 H42 V18Z M26 58 V81 H43 V58Z',
    C:'M68 39 H41 V21 H26 V79 H41 V60 H68 V89 L57 100 H11 L0 89 V11 L11 0 H57 L68 11Z',
    D:'M0 0 H56 L69 13 V87 L56 100 H0Z M27 21 V79 H42 V21Z',
    E:'M0 0 H61 V22 H27 V39 H56 V60 H27 V78 H61 V100 H0Z',
    F:'M0 0 H61 V23 H27 V41 H55 V62 H27 V100 H0Z',
    G:'M68 34 H41 V21 H26 V79 H42 V63 H34 V44 H68 V89 L57 100 H11 L0 89 V11 L11 0 H57 L68 11Z',
    H:'M0 0 H26 V38 H43 V0 H69 V100 H43 V60 H26 V100 H0Z',
    I:'M0 0 H27 V100 H0Z',
    J:'M10 100 L0 90 V61 H25 V79 H40 V0 H66 V89 L55 100Z',
    L:'M0 0 H27 V78 H60 V100 H0Z',
    M:'M0 0 H33 L46 50 L59 0 H92 V100 H68 V44 L55 100 H37 L24 44 V100 H0Z',
    N:'M0 0 H25 L48 52 V0 H72 V100 H47 L24 48 V100 H0Z',
    O:'M0 11 L11 0 H58 L69 11 V89 L58 100 H11 L0 89Z M27 21 V79 H42 V21Z',
    P:'M0 0 H57 L68 11 V55 L57 66 H27 V100 H0Z M27 21 V45 H42 V21Z',
    R:'M0 0 H57 L68 11 V52 L58 62 L73 100 H45 L33 65 H27 V100 H0Z M27 21 V44 H42 V21Z',
    S:'M67 33 H41 V20 H26 V35 L67 53 V89 L56 100 H11 L0 89 V67 H26 V80 H41 V66 L0 48 V11 L11 0 H56 L67 11Z',
    T:'M0 0 H68 V23 H47 V100 H21 V23 H0Z',
    U:'M0 0 H27 V79 H42 V0 H69 V89 L58 100 H11 L0 89Z',
    V:'M0 0 H27 L37 70 L47 0 H74 L56 100 H18Z',
    W:'M0 0 H27 L33 66 L43 0 H69 L79 66 L85 0 H112 L95 100 H65 L56 45 L47 100 H17Z',
    Y:'M0 0 H27 L39 37 L51 0 H78 L52 63 V100 H26 V63Z'
  }
};
const black='#100d18';
const radians = degrees => degrees*Math.PI/180;
function render(plan, wide) {
  const {cut, face, ink, depth, flash, tilt, rake, device, key, provider} = plan;
  const lines = (wide ? plan.wide : plan.compact).toUpperCase().split('|');
  const portrait = provider==='baddiehub' || provider==='xmega';
  const two = lines.length===2;
  let seed = 1;
  for (const letter of key) seed = (seed * 31 + letter.charCodeAt(0))|0;
  function rand(n=1) {
    seed = Math.imul(seed,1664525)+1013904223|0;
    return n * (seed>>>0)/4294967296;
  }
  const range = n => rand(2*n)-n;
  const scale = 2;
  const canvas = createCanvas(780*scale,520*scale);
  const c = canvas.getContext('2d');
  c.scale(scale,scale);
  c.translate(390,260);
  c.rotate(radians(tilt));
  c.transform(1,0,-rake/100,1,0,0);
  c.lineJoin='round';
  const type = (...styles)=>styles.includes(cut);
  const tagged = (...tags)=>tags.includes(device);
  const length = Math.max(...lines.map(l=>l.length));
  const cap = lines.length===3 ? 190 : two ? (wide?127:portrait?240:166) :
    Math.min(wide ? 111 : portrait ? 196 : 139, (wide ? 61 : 75) + 410/length);
  const width = Math.min(538, (wide?96:105) * length + 94);
  const hw=width/2, hh=cap/2;
  function poly(color, ...points) {
    c.fillStyle=color;
    c.beginPath();
    for (let i=0; i<points.length; i+=2) c.lineTo(points[i],points[i+1]);
    c.closePath();
    c.fill();
  }
  function dot(x,y,r,color) {
    c.fillStyle=color;
    c.beginPath(); c.arc(x,y,r,0,Math.PI*2); c.fill();
  }
  function rect(x,y,w,h,color) { c.fillStyle=color; c.fillRect(x,y,w,h); }
  function burst(x,y,w,h,count,color,inner=.41) {
    const p=[];
    for (let i=0;i<count*2;i++) {
      const theta=Math.PI*i/count, r=(i%2?inner:1)*(1+range(.14));
      p.push(x+w*Math.cos(theta)*r,y+h*Math.sin(theta)*r);
    }
    poly(color,...p);
  }
  function torn(x,y,w,h,color,rough) {
    const p=[];
    for(let i=0;i<=w;i+=5) p.push(x+i,y+range(rough));
    p.push(x+w,y,x+w+range(rough),y+h*.67,x+w,y+h);
    for(let i=w;i>=0;i-=5) p.push(x+i,y+h+range(rough));
    p.push(x,y+h,x+range(rough),y+h*.38);
    poly(color,...p);
  }
  function offset(sign,amount) {return sign*(hh+amount);}
  function dots(x,y,w,h,color) {
    for(let i=0;i<w;i+=5) for(let j=0;j<h;j+=5)
      dot(x+i,y+j,1.55*(1-i/w),color);
  }
  const board=type('hazard','metal','stamp','ticket','cinema');
  // Silhouette, surround and print registration marks.
  if(board) {
    const end=hw+23;
    const rim=type('hazard','ticket')?24:15;
    const v=hh+rim;
    poly(black,-end,-v+8,-end+8,-v,end-10,-v,end,-v+10,end,v-8,end-9,v,-end+10,v,-end,v-10);
    for(const s of [-1,1]) {
      rect(-hw,s*v-(s>0?6:-3),width,3,type('metal')?'#acb7c7':depth);
      if(tagged('stripes')||type('hazard')) {
        for(let x=-hw+5;x<hw-18;x+=27) {
          const y=s*(hh+9);
          poly(flash,x,y,x+14,y,x+22*s,y+12*s,x+8*s,y+12*s);
        }
      }
      if(tagged('sprockets')) for(let x=-hw+4;x<hw;x+=21) rect(x,s*(hh+13)-3,11,6,ink);
      if(type('metal','hazard')) for(const side of [-1,1]) {
        const x=s*(hw+11), y=side*(v-13);
        dot(x,y+1,7,depth); dot(x,y,5.5,'#8d8b87');dot(x-1.5,y-2,2.4,'#fff6dc');
        rect(x-4,y-.8,8,1.7,black);
      }
      if(type('ticket')) dot(s*(hw+14),0,7,flash);
    }
  }
  if(type('sun','acid')) {
    const n=type('sun')?20:11;
    if(type('sun')) burst(-hw*.4,0,hw*.77,hh+35,n,flash,.62);
    for(let i=0;i<n;i++) {
      const x=range(hw),y=range(hh);
      dot(x,y,rand(25)+21,depth);
      dot(x,y,rand(17)+19,flash);
    }
  }
  if(type('impact','claw','punk')) {
    for(let i=0;i<38;i++) {
      const x=range(hw*.84),y=range(hh*.79),w=rand(35)+16,h=rand(49)+hh*.48;
      poly(i%3===0?flash:depth,x-w*1.9,y+h,x-w,y-h*.23,x+w*1.75,y-h,x+w,y+h*.35);
    }
    for(let i=0;i<100;i++) dot(range(hw+20),range(hh+24),rand(3)+.6,i%2?depth:flash);
  }
  if(type('pop')) {
    burst(-hw*.65,-hh*.87,95,45,11,flash);
    burst(hw*.52,hh*.96,102,43,13,flash);
    for (let i=0;i<4;i++) {
      const x=(i>1?1:-1)*hw*(.87+rand(.12)),y=range(hh);
      burst(x,y,46,26,5,depth);
    }
  }
  if(type('vhs')) {
    for (let i=0;i<65;i++) {
      const x=range(hw+2), y=range(hh+13);
      rect(x-35,y,rand(78),1+rand(4),i%2?depth:flash);
    }
  }
  if(!board) torn(-hw-5,-hh-2,width+10,cap+10,black,type('glitter')?5:12);
  if(tagged('dots')) dots(-hw,-hh,width,cap,depth);
  if(tagged('heart')) {
    c.save(); c.translate(hw*.76,-hh*.7);c.scale(.7,.7); c.fillStyle=flash;
    c.fill(new Path2D('M0 43 L-46 1 C-85 -45 -22 -73 0 -37 C28 -73 83 -43 46 1Z'));c.restore();
  }
  for (const sign of [-1,1]) {
    if(tagged('stars','diamond')) {
      const x=sign*hw*.74,y=sign*hh;
      burst(x,y,32,31,4,flash,.33);burst(x,y,22,19,4,ink,.22);
      burst(x-sign*38,y,13,16,4,ink,.35);
    }
    if(tagged('brackets')) {
      rect(sign*(hw+6),-hh-9,sign*6,cap+18,flash);
      for(const side of [-1,1]) rect(sign*(hw+12),side*(hh+3),-sign*50,side*6,flash);
    }
    if(tagged('circuit','bars','speed')) {
      for(let i=0;i<3;i++) {
        const x=sign*(hw+21-i*12), y=offset(sign,3+i*5);
        rect(x,y,-sign*(70+rand(140)),2+rand(3),i===1?flash:depth);
        if(tagged('circuit')) dot(x,y,4,flash);
      }
    }
    if(tagged('tick','cross')) {
      const x=sign*(hw-34),y=sign*(hh+6);
      poly(flash,x-31,y-10,x-5,y,x+32,y-28,x-3,y+12);
      if(tagged('cross')) poly(flash,x+22,y+18,x+33,y+12,x-21,y-18,x-28,y-17);
    }
    if(tagged('pulse')) {
      const x=sign*hw*.6,y=sign*(hh+8);
      poly(flash,x-60,y,x-10,y,x-3,y-22,x+4,y+6,x+12,y,x+60,y,x+12,y+4,x+1,y+15,x-3,y-7,x-7,y+4,x-60,y+4);
    }
    if(tagged('slashes','scratches','thorn')) for(let i=0;i<6;i++) {
      const x=range(hw*.85),y=sign*(hh-10),w=tagged('thorn')?19:74;
      poly(flash,x,y,x+sign*w,y-sign*23,x+sign*w*.51,y+sign*(30+rand(19)));
    }
  }

  // Fit the ink bounds, not advances. Punctuation stays on its baseline.
  const gap = type('collage') ? 15 : 10;
  let split = two ? Math.max(.36, Math.min(.64,lines[1].length/(lines[0].length+lines[1].length))) : 1;
  if (two && (length>11 || lines[0].length===lines[1].length)) split=.5;
  if (two && key.endsWith('_unacceptable_devices')) split=.39;
  const glyphs=[];
  for (let row=0;row<lines.length;row++) {
    const line=lines[row];
    const h=lines.length===3 ? (cap-2*gap)/3 : two ? (cap-gap)*(row?1-split:split) : cap;
    const center=lines.length===3 ? (row-1)*(h+gap) : row ? hh-h/2 : -hh+h/2;
    const parts=Array.from(line).map((ch,i)=>{
      const f=type('collage')? ['heavy','narrow','slab','heavy'][(i+row)%4] : face;
      const font='100px zc'+(masters[f]?'heavy':f);
      c.font=font;
      const path=masters[f]?.[ch] ? new Path2D(masters[f][ch]) : null;
      const metrics=c.measureText(ch);
      const [l,t,r,b]=path ? path.computeTightBounds() :
        [-metrics.actualBoundingBoxLeft,-metrics.actualBoundingBoxAscent,
          metrics.actualBoundingBoxRight,metrics.actualBoundingBoxDescent];
      const unit = (/[-,]/.test(ch) ? 72 : Math.max(1,b-t));
      const advance= ch===' ' ? (type('collage')?.93:.47) : (r-l)/unit + (type('collage')?.32:face==='block'?(length>11?.108:.08):.075);
      return {ch,font,path,l,t,r,b,unit,advance};
    });
    const sum=parts.reduce((n,g)=>n+g.advance,0);
    const w=Math.min(width,sum*h*(wide?2.45:1.72));
    let x=-w/2;
    for(const [i,p] of parts.entries()) {
      const cell=w*p.advance/sum;
      const cx=x+cell/2;
      x+=cell;
      if(p.ch===' ') continue;
      const wave=Math.sin(Math.PI*(cx/w+.5));
      const jump=type('pop','acid')?(.5-wave)*h*.13+range(h*.045):type('impact','punk','collage')?range(length>11?1:3):0;
      const zoom=type('impact','claw')?1+range(length>11?.013:.045):type('pop')?1+range(.067):1;
      const roll=range(type('collage')?7:type('acid','pop')?5:type('punk')?4:type('impact')?1.5:0);
      const cy=center+jump+(p.ch===','?h*.45:0);
      const paper=[ink,depth,ink,ink,flash,ink,depth][(i+row)%7];
      c.save();
      c.translate(cx,cy);c.rotate(radians(roll));
      if (type('collage')) {
        torn(-cell*.55,-h*.53,cell*1.09,h*1.2,black,4);
        torn(-cell*.54,-h*.58,cell*1.06,h*1.15,paper,4);
        if((i+row)%3===0) dots(-cell*.5,-h*.54,cell,h,'#201420ab');
      }
      c.restore();
      glyphs.push({p,cx,cy,roll,xScale:w/sum/p.unit,yScale:h*zoom/p.unit,row});
    }
  }
  function pass(dx,dy,color,stroke) {
    for (const g of glyphs) {
      const {p,cx,cy,roll,xScale,yScale,row}=g;
      c.save();
      c.translate(cx+dx,cy+dy); c.rotate(radians(roll));
      c.scale(xScale,yScale);c.translate(-(p.l+p.r)/2,-(p.t+p.b)/2);
      c.font=p.font;
      c.fillStyle=c.strokeStyle=color || (row && !type('hazard','collage','impact')? flash:ink);
      c.lineWidth=stroke/xScale;
      if (p.path) {
        if(stroke) c.stroke(p.path);
        c.fill(p.path,'evenodd');
      } else {
        if(stroke) c.strokeText(p.ch,0,0);
        c.fillText(p.ch,0,0);
      }
      c.restore();
    }
  }
  if(type('collage')) pass(0,0,black,.85);
  else {
    const extrusion=type('pop','impact','acid')?14:6;
    pass(1,extrusion,black,12);
    if(type('vhs','punk')) {
      pass(-6,-2,flash,2);
      pass(6,3,depth,2);
    } else for(let i=extrusion;i>0;i-=2) pass(-i*.32,i,depth,4);
    pass(0,0,black,face==='block'?(length>=12?5:4):6);
    pass(0,0,null,face==='block'||length>12?0:face==='mono'||face==='italic'?2.6:1.1);
  }
  c.globalCompositeOperation='source-atop';
  if(type('vhs')) {
    for(let y=-hh;y<hh;y+=6) rect(-hw,y,width,.85,'#09041259');
    for(let i=0;i<(length>10?9:19);i++) rect(range(hw),range(hh),rand(76),rand(2.8),i%2?depth:flash);
  }
  if(type('metal','glitter','cinema')) {
    const shine=c.createLinearGradient(0,-hh,0,hh);
    shine.addColorStop(0,'#ffffff26'); shine.addColorStop(.46,'#fffff830');
    shine.addColorStop(.47,'#2014334a'); shine.addColorStop(.8,'#15152200');
    rect(-hw,-hh,width,cap,shine);
  }
  const grit=type('impact','punk','stamp','claw','hazard','collage');
  for(let i=0;i<(grit?1500:330);i++) {
    const x=range(hw+20),y=range(hh+28),s=rand(grit?2.6:1.8);
    poly(i%5===0?'#ffffee74':'#160c1689',x,y,x+s,y-s,x+s*1.45,y+rand(3),x-s,y+s);
  }
  if(grit || type('pop')) for(let i=0;i<22;i++) {
    let x=range(hw),y=range(hh);
    c.strokeStyle='#28192388';c.lineWidth=.45+rand(1.4);
    c.beginPath();c.moveTo(x,y);
    const direction=rand()>.5?1:-1;
    for(let j=0;j<7;j++) c.lineTo(x+=rand(5)*direction,y-=rand(6));
    c.stroke();
  }
  return canvas.toBuffer('image/png');
}

async function build() {
  const assets=new Map();
  let provider;
  for (let row of fs.readFileSync(__dirname+'/direction.txt','utf8').split('\n')) {
    if (!row || row.startsWith('#')) continue;
    if(row.startsWith('[')) {provider=row.slice(1,-1);continue;}
    const [words,spec]=row.split(' : ');
    const [compact,alt]=words.split(' / '), wide=alt==='='?compact:alt;
    const [cut,face,a,b,d,tilt,rake,device]=spec.split(' ');
    const item = catalog.find(r=>r.provider===provider && r.title===compact.replaceAll('|',' '));
    if(!item || item.title!==wide.replaceAll('|',' ')) throw Error(row);
    const key='show_'+provider+'_'+item.title.toLowerCase().replace(/[^a-z0-9]+/g,'_').replace(/^_|_$/g,'');
    if(assets.has(key)) throw Error('duplicate '+key);
    item.asset=key;
    assets.set(key,{provider,compact,wide,cut,face,ink:'#'+a,depth:'#'+b,flash:'#'+d,tilt:+tilt,rake:+rake,device,key});
  }
  for (const r of catalog) {
    if(r.provider==='cs_show') r.asset='SeriesArtwork.poster / SeriesArtwork.titleLogo';
    else if(r.status==='excluded') r.asset=null;
    else if(!assets.has(r.asset)) throw Error('unmapped '+r.title);
  }
  fs.writeFileSync(__dirname+'/catalog.json', JSON.stringify(catalog,null,2)+'\n');
  // Local gold fallback for the known series. A supplied logo always takes precedence.
  assets.set('show_prepared',{key:'show_prepared',wide:'Always Be Prepared',cut:'stamp',
    face:'block',ink:'#ffce54',depth:'#843c10',flash:'#ffa414',tilt:0,rake:0,device:'none'});
  assets.set('show_weekly',{key:'show_weekly',wide:'This Week',cut:'vhs',
    face:'block',ink:'#fffbec',depth:'#f42156',flash:'#52fdfa',tilt:-2,rake:10,device:'bars'});
  for(const [key,plan] of assets) {
    if (process.argv[2] && !new RegExp(process.argv[2]).test(key)) continue;
    for(const wide of [false,true]) {
      if(!wide && !plan.compact) continue;
      const png=render(plan,wide);
      const file=out+'/'+key+(wide?'_wide':'')+'.webp';
      await sharp(png).trim({threshold:2}).resize({width:wide?768:416,height:wide?350:310,fit:'inside'})
        .extend({top:2,bottom:2,left:2,right:2,background:'#00000000'})
        .webp({quality:80,alphaQuality:78,effort:5}).toFile(file);
    }
  }
}
build().catch(e=>{console.error(e);process.exitCode=1;});
