package app.awo.engine

/**
 * The image engine's shaders. The steps run in a fixed order, by their numbers. Preview, thumbnails and
 * export all run exactly this code; only the output size differs.
 *
 * Everything between the first and the last pass happens in one working space, linear Display P3, whatever
 * the file was stored in, so the same photo comes out the same from an sRGB and from a P3 file.
 * "Linear" is light; "gamma" is the sRGB curve, which is close to how brightness looks.
 */
internal object Shaders {
    const val VERTEX = """#version 300 es
out vec2 vUv;
void main(){ vec2 p=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2)); vUv=p; gl_Position=vec4(p*2.-1.,0.,1.); }
"""

    private const val HEAD = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;
in vec2 vUv;
out vec4 o;
vec3 toLin(vec3 c){ return mix(c/12.92, pow((max(c,0.)+.055)/1.055, vec3(2.4)), step(.04045,c)); }
vec3 toGam(vec3 c){ c=max(c,0.); return mix(c*12.92, 1.055*pow(c,vec3(1./2.4))-.055, step(.0031308,c)); }
float gam(float y){ return toGam(vec3(y)).x; }
float lin(float y){ return toLin(vec3(y)).x; }
float hi3(vec3 c){ return max(c.r,max(c.g,c.b)); }
float lo3(vec3 c){ return min(c.r,min(c.g,c.b)); }
"""

    /**
     * Steps 4–7: everything that acts on a pixel alone, before the local tools need to know its surroundings.
     *
     * A tone curve run on red, green and blue separately bends the hue: orange turns yellow as it brightens.
     * So every tone tool runs its curve on the strongest and weakest of the three and puts the middle one back
     * at the same place between them, the way camera raw converters do.
     */
    private const val EARLY = """
uniform vec3 uLuma; uniform mat3 uPreWb, uWb, uEdge;
uniform float uPreEv, uEv, uPreCon, uCon;
vec3 ends(vec3 c, float lo, float hi, float flo, float fhi){ return hi-lo<1e-5 ? vec3(fhi) : flo+(c-lo)*((fhi-flo)/(hi-lo)); }
float expo1(float v, float ev){ return 1.-pow(1.-clamp(v,0.,1.), exp2(ev)); }
vec3 expo(vec3 c, float ev){
  if(ev==0.) return c;
  if(ev<0.) return c*exp2(ev);                            // less light is exactly less light
  // More light rolls off before white: the white of the file being written, so a vivid colour brightens up to the
  // edge an sRGB file can hold and no further. Moving towards white is the same in any space; only the ends are read there.
  vec3 f=uEdge*c; float lo=lo3(f), hi=hi3(f);
  return ends(c,lo,hi,expo1(lo,ev),expo1(hi,ev));
}
const float GREY=.46;                                     // mid grey, 18 % light
float contrast1(float g, float k){
  if(k<0.) return g+k*2.1*g*(1.-g)*(g-GREY);              // flatter through the middle; black and white stay put
  float n=1.+1.15*k; return g<GREY ? GREY*pow(g/GREY,n) : 1.-(1.-GREY)*pow((1.-g)/(1.-GREY),n);
}
// The curve runs on the strongest and weakest channel as the file being written has them, like Exposure, so a vivid
// colour steepens up to the edge the file can hold and not past it; the middle one keeps its place between them in light.
float contrast0(float v, float k){ float x=clamp(v,0.,1.); return lin(contrast1(gam(x),k))+v-x; }     // past an end, moves with it
vec3 contrast(vec3 c, float k){
  if(k==0.) return c;
  vec3 f=uEdge*c; float lo=lo3(f), hi=hi3(f);
  return ends(c,lo,hi,contrast0(lo,k),contrast0(hi,k));
}
vec3 pre(vec3 c){ return contrast(expo(max(uPreWb*c,0.),uPreEv),uPreCon); }
// Warmth and Tint change the colour of the light, not how bright things are: each colour keeps its own luminance. Bringing
// back only mid grey's left vivid colours darker: foliage when cooling, sky when warming (x0.91 to x0.98 at 50).
vec3 lightColour(vec3 c){
  vec3 w=max(uWb*c,0.); float y=dot(uLuma,w); if(y<1e-7) return w;
  float Y=dot(uLuma,c); w*=Y/y;
  // ...and where its new colour is past what the file can hold (a bright sky turned bluer), it gives up colour, not light
  float lim=max(1.,hi3(uEdge*c)), top=hi3(uEdge*w);
  if(top>lim && top>Y) w=Y+(w-Y)*max((lim-Y)/(top-Y),0.);
  return w;
}
vec3 early(vec3 c){ return contrast(expo(lightColour(c),uEv),uCon); }
"""

    /**
     * Steps 1–2: geometry. The photo is read as light, so shrinking it averages light: a fine black-and-white
     * check is half as bright as white, not a dark grey. Enlarging and turning work in gamma, where the
     * sharper filter's ripples are even and don't show.
     */
    const val GEOMETRY = HEAD + """
uniform sampler2D uTex; uniform mat3 uGeo, uIn; uniform vec4 uTile, uSub; uniform bool uSmooth; uniform float uShrink;
vec4 cr(float f){ return vec4(f*(-.5+f*(1.-.5*f)), 1.+f*f*(-2.5+1.5*f), f*(.5+f*(2.-1.5*f)), f*f*(-.5+.5*f)); }
vec3 enlarge(vec2 uv){
  ivec2 n=textureSize(uTex,0); vec2 p=uv*vec2(n)-.5; vec2 c=floor(p), f=p-c; vec4 wx=cr(f.x), wy=cr(f.y); vec3 s=vec3(0.);
  for(int j=0;j<4;j++) for(int i=0;i<4;i++) s+=toGam(texelFetch(uTex,clamp(ivec2(c)+ivec2(i-1,j-1),ivec2(0),n-1),0).rgb)*wx[i]*wy[j];
  return toLin(clamp(s,0.,1.));
}
float keys(float x){ x=abs(x); return x<1. ? 1.+x*x*(1.5*x-2.5) : x<2. ? 2.+x*(-4.+x*(2.5-.5*x)) : 0.; }
vec3 shrink(vec2 uv){
  float lod=floor(log2(uShrink)); float r=uShrink/exp2(lod);   // the stored half-sizes do most of it, this filter the rest
  ivec2 n=textureSize(uTex,int(lod)); vec2 p=uv*vec2(n)-.5; ivec2 c=ivec2(floor(p)); int R=int(ceil(2.*r)); vec3 s=vec3(0.); float m=0.;
  for(int j=1-R;j<=R;j++) for(int i=1-R;i<=R;i++){
    vec2 d=(vec2(c+ivec2(i,j))-p)/r; float w=keys(d.x)*keys(d.y); if(w==0.) continue;
    s+=texelFetch(uTex,clamp(c+ivec2(i,j),ivec2(0),n-1),int(lod)).rgb*w; m+=w;
  }
  return clamp(s/m,0.,1.);
}
void main(){
  vec2 s=(uGeo*vec3(uTile.xy+vUv*uTile.zw,1.)).xy;
  s=(clamp(s,0.,1.)-uSub.xy)/uSub.zw;
  o=vec4(uIn*(uSmooth?enlarge(s):uShrink>1.02?shrink(s):textureLod(uTex,s,0.).rgb),1.);
}
"""

    /**
     * Step 3, first half: brightness and the two colour differences, each also slightly blurred. Judging
     * "is this the same surface?" on the blurred copy is what lets the second half see past the noise itself.
     * The light is averaged before it is encoded: noise is added light, so it averages out in light, where the
     * curve of the encoding can't turn it into a shift of colour.
     */
    const val DENOISE_LOOK = HEAD + """
uniform sampler2D uTex; uniform vec2 uPx;
vec3 ycc(vec3 c){ float y=dot(c,vec3(.25,.5,.25)); return vec3(y,c.r-y,c.b-y); }
void main(){
  vec3 s=vec3(0.);
  for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++) s+=texture(uTex,vUv+vec2(i,j)*uPx).rgb*(i==0?2.:1.)*(j==0?2.:1.);
  o=vec4(ycc(toGam(s/16.)),1.);
}
"""

    /** Step 3: averages what looks like the same surface. How alike is "alike" comes from the noise measured in this photo. */
    const val DENOISE = HEAD + """
uniform sampler2D uTex, uLook; uniform vec2 uPx; uniform float uAmt, uNoise;
vec3 ycc(vec3 c){ float y=dot(c,vec3(.25,.5,.25)); return vec3(y,c.r-y,c.b-y); }
void main(){
  vec3 me=ycc(toGam(texture(uTex,vUv).rgb)), at=texture(uLook,vUv).rgb;
  float n=uNoise*(.35+.65*uAmt), hy=1./(2.*n*n*2.), hc=1./(2.*n*n*3.2);
  vec2 ly=vec2(0.); float yy=0.; vec3 c0=vec3(0.), cc=vec3(0.);
  for(int j=-3;j<=3;j++) for(int i=-3;i<=3;i++){
    vec2 d=vec2(i,j); float w=exp(-dot(d,d)/12.);
    vec2 p=vUv+d*uPx; vec3 l=texture(uLook,p).rgb, q=l-at;
    float a=w*exp(-max(q.x*q.x-n*n*.18,0.)*hy-dot(q.yz,q.yz)*hc*.5), t=ycc(toGam(texture(uTex,p).rgb)).x; ly+=vec2(t,1.)*a; yy+=t*t*a; c0+=vec3(l.yz,1.)*a;
  }
  // Colour noise comes in blotches, so it is looked for further out. "The same colour" is judged against the colour
  // of the pixel's own surface, already calmed, not against its own noisy colour, which would only keep its noise.
  // A step in brightness of three times what noise can make is an edge, and colour doesn't cross it.
  vec3 ref=vec3(at.x,c0.xy/c0.z);
  for(int j=-3;j<=3;j++) for(int i=-3;i<=3;i++){
    vec2 d=vec2(i,j); float w=exp(-dot(d,d)/12.);
    vec3 q=texture(uLook,vUv+d*uPx*3.).rgb, e=q-ref;
    float b=w*exp(-max(dot(e.yz,e.yz)-n*n*.5,0.)*hc*3.-e.x*e.x*hy*.8); cc+=vec3(q.yz,1.)*b;
  }
  // What varies more than noise can is detail, and that part is given back (a Wiener filter)
  float f=ly.x/ly.y, v=max(yy/ly.y-f*f-uNoise*uNoise,0.), keep=v/(v+uNoise*uNoise*2.*(.3+1.4*uAmt));
  float y=mix(me.x,f+keep*(me.x-f),min(1.,uAmt*2.5)); vec2 c=mix(me.yz,cc.xy/cc.z,min(1.,uAmt*2.5));
  vec3 g; g.r=c.x+y; g.b=c.y+y; g.g=(y-.25*g.r-.25*g.b)/.5;
  o=vec4(toLin(clamp(g,0.,1.)),1.);
}
"""

    // ---- The surroundings of each pixel, worked out once on a 512 px copy of the whole picture, so a tile
    // of a 50 MP export and the preview on screen agree.

    /** The small copy: its light, and in the last place how bright it looks. */
    const val PROXY = HEAD + EARLY + """
uniform sampler2D uTex; uniform mat3 uGeo, uIn;
void main(){ vec3 c=early(pre(uIn*texture(uTex,clamp((uGeo*vec3(vUv,1.)).xy,0.,1.)).rgb)); o=vec4(c,gam(dot(c,uLuma))); }
"""
    const val STATS = HEAD + """
uniform sampler2D uTex, uDark;
void main(){ float i=texture(uTex,vUv).a, d=texture(uDark,vUv).r; o=vec4(i,i*i,d,i*d); }
"""
    const val BLUR = HEAD + """
uniform sampler2D uTex; uniform vec2 uDir;                // one sigma, in uv
void main(){ vec4 s=vec4(0.); float n=0.; for(int i=-10;i<=10;i++){ float t=float(i)*.25; float w=exp(-.5*t*t); s+=texture(uTex,vUv+uDir*t)*w; n+=w; } o=s/n; }
"""

    /** A guided filter: brightness of the area as a line through the pixel's own, so edges stay put and nothing glows. */
    const val GUIDE = HEAD + """
uniform sampler2D uWide, uNear;
void main(){
  vec2 w=texture(uWide,vUv).xy, n=texture(uNear,vUv).xy;
  float vw=max(w.y-w.x*w.x,0.), vn=max(n.y-n.x*n.x,0.);
  float a=vw/(vw+.006), b=vn/(vn+.0028);
  o=vec4(a,w.x*(1.-a),b,n.x*(1.-b));
}
"""

    // Step 9's groundwork. Haze adds the light of the air, and more of it the further away something is. In a clear
    // view nearly every small area has something dark in one colour, so where nothing is dark, that is air.

    /**
     * The darkest channel in each area, one direction at a time. Measured against the air's own colour once that is known.
     * Taking the darkest of an area pulls the dark side of an edge into the bright side; growing the result back by the same
     * amount [uGrow] puts the edge where it was, so a bright wall beside a dark one isn't left hazy along their edge, which glows.
     */
    const val DARK = HEAD + """
uniform sampler2D uTex, uAir; uniform vec2 uDir; uniform bool uFirst, uAirOn, uGrow;
void main(){
  vec3 a=uAirOn?max(texture(uAir,vec2(.5)).rgb,.05):vec3(1.); float m=uGrow?-1e3:1e3;
  for(int i=-6;i<=6;i++){ vec4 t=texture(uTex,vUv+uDir*float(i)); float v=uFirst?lo3(t.rgb/a):t.r; m=uGrow?max(m,v):min(m,v); }
  o=vec4(m,0.,0.,1.);
}
"""

    /** The colour of the air: the average of the haziest part of the picture. One pixel. */
    const val AIR = HEAD + """
uniform sampler2D uTex, uDark; uniform vec3 uLuma;
void main(){
  float top=0.; for(int j=0;j<40;j++) for(int i=0;i<40;i++) top=max(top,texture(uDark,(vec2(i,j)+.5)/40.).r);
  vec4 s=vec4(0.);
  for(int j=0;j<40;j++) for(int i=0;i<40;i++){ vec2 p=(vec2(i,j)+.5)/40.; float w=smoothstep(.82*top,top+1e-4,texture(uDark,p).r); s+=vec4(texture(uTex,p).rgb,1.)*w; }
  vec3 a=s.rgb/max(s.a,1e-4); float y=dot(a,uLuma); a=mix(vec3(y),a,.85);          // a coloured wall is not air: lean to grey
  o=vec4(clamp(a*max(1.,.55/max(y,1e-3)),0.,1.),1.);
}
"""

    /** How hazy each place is, with edges kept, as a line through the pixel's own brightness. */
    const val HAZE = HEAD + """
uniform sampler2D uTex;
void main(){ vec4 m=texture(uTex,vUv); float a=(m.w-m.x*m.z)/(max(m.y-m.x*m.x,0.)+.0012); o=vec4(a,m.z-a*m.x,0.,1.); }
"""

    private const val CLEAR = """
// How much of the scene's own light gets through. A little darkness is normal in a clear view and isn't counted as haze.
// Taking haze away, the amount is the share of the veil that goes: 50 leaves half of it, the same as halfway between the
// photo and the photo with all of it gone. Scaling the light let through instead would do little until the very end.
float veil(float d, float k){ d=d*d/(d+.01); if(k<=0.) return 1.+k*(.06+.5*d); float t=max(1.-.95*d,.14); return t/(t+k*(1.-t)); }
"""

    /** Taking haze away takes light away too. This finds how much to give back, so the picture doesn't go dim. One pixel. */
    const val LIFT = HEAD + CLEAR + """
uniform sampler2D uTex, uHazeMap, uAir; uniform vec3 uLuma; uniform float uHaze;
void main(){
  vec3 a=texture(uAir,vec2(.5)).rgb; float was=0., is=0.;
  for(int j=0;j<32;j++) for(int i=0;i<32;i++){ vec2 p=(vec2(i,j)+.5)/32.; vec4 c=texture(uTex,p); vec2 q=texture(uHazeMap,p).xy; float t=veil(min(clamp(q.x*c.a+q.y,0.,1.),lo3(c.rgb/max(a,.05))),uHaze); was+=c.a; is+=gam(dot(clamp((c.rgb-a)/t+a,0.,1.),uLuma)); }
  o=vec4(a,uHaze>0.?clamp(1.2*log2(was/max(is,1e-3)),0.,1.1):0.);
}
"""

    /** Steps 4–16, in one pass. Output is gamma. */
    const val MAIN = HEAD + EARLY + CLEAR + """
uniform sampler2D uTex, uGuide, uHazeMap, uAir, uCurve, uMixer;
uniform vec4 uTile;
uniform float uHigh, uShad, uWhite, uBlack, uHaze, uClar, uSat, uVib, uSkin, uBlue, uBal, uFade, uVig;
uniform bool uCurveOn, uMixOn, uLabOn;
uniform vec2 uShTint, uMdTint, uHiTint; uniform vec3 uZoneLight; uniform float uBlendW;
uniform mat3 uToLms, uFromLms, uToFile, uGeo;
uniform int uSkinN; uniform vec4 uSkinAt[4], uSkinZone[4]; uniform float uSkinReach[4];
uniform vec3 uFileLuma;
const mat3 LAB=mat3(.2104542553,1.9779984951,.0259040371, .7936177850,-2.4285922050,.7827717662, -.0040720468,.4505937099,-.8086757660);
// LAB's inverse, written out. Worked out per pixel with inverse(), a Pixel 10 Pro XL's GPU got it about 10 % small, and
// every colour tool darkened the whole picture; other GPUs got it right.
const mat3 LABI=mat3(1.,1.,1., .3963377774,-.1055613458,-.0894841775, .2158037573,-.0638541728,-1.2914855480);
const float TAU=6.28318530718;
vec3 cbrt3(vec3 v){ return sign(v)*pow(abs(v),vec3(1./3.)); }

// 8 Whites, Blacks: move the two ends of the range. The shoulder and toe are curves, so nothing that had detail is cut off.
float whites1(float g){
  float m=.24*abs(uWhite), x=g+sign(uWhite)*m*g*g*g; if(uWhite<0.) return x;
  float u=(x-1.+m)/m; return u<0.?x:1.-m+m*(u-.25*u*u);
}
float blacks1(float g){
  float m=.17*abs(uBlack), d=1.-g, x=g+sign(uBlack)*m*d*d*d*d; if(uBlack>0.) return x;
  float u=(m-x)/m; return u<0.?x:m*(1.-.5*u)*(1.-.5*u);
}
float ends1(float v){ float x=clamp(v,0.,1.), g=gam(x); if(uWhite!=0.) g=whites1(g); if(uBlack!=0.) g=blacks1(g); return lin(g)+v-x; }
// 8 Highlights, Shadows go by the brightness [b] of the area, so texture inside it keeps its contrast.
// Pulled down, highlights stop short of white itself: what was blown out stays bright instead of turning into grey card.
vec3 tones(vec3 c, float b){
  if(uHigh!=0.||uShad!=0.) c=expo(c, uHigh*1.05*smoothstep(.30,.95,b)*(uHigh<0.?1.-.5*smoothstep(.78,1.,b):1.) + uShad*1.55*(1.-smoothstep(.03,.62,b)));
  if(uWhite==0.&&uBlack==0.) return c;
  // Like Exposure and Contrast, the ends are where the file being written has them, so a vivid colour isn't pushed past its edge
  vec3 f=uEdge*c; float lo=lo3(f), hi=hi3(f);
  return ends(c,lo,hi,ends1(lo),ends1(hi));
}
// How far a colour is from grey towards the edge of what the file can hold: 1 is the edge.
float reach(vec3 c){ float y=clamp(dot(c,uFileLuma),1e-4,.9999); return max((hi3(c)-y)/(1.-y),(y-lo3(c))/y); }
vec3 light(vec3 lab){ vec3 r=LABI*lab; return uFromLms*(r*r*r); }
// The hues and strengths skin has, from the lightest to the darkest
float skinHue(vec3 lab){ float C=length(lab.yz), hd=degrees(atan(lab.z,lab.y)); if(hd<0.) hd+=360.;
  return smoothstep(16.,40.,hd)*(1.-smoothstep(80.,100.,hd))*smoothstep(.002,.012,C)*(1.-smoothstep(.15,.21,C))*smoothstep(.10,.22,lab.x); }
// How sure it is that this pixel is the skin of one of the people found (edit/SkinTones.kt): judged by its colour as the
// photo has it, close to that face's own skin, and by where it is, on that person. A wall of the same hue isn't either.
float people(vec2 at){
  vec3 o=LAB*cbrt3(uToLms*max(texture(uTex,vUv).rgb,0.)); vec2 s=(uGeo*vec3(at,1.)).xy; float w=0.;
  for(int i=0;i<4;i++){
    if(i>=uSkinN) break;
    vec4 z=uSkinZone[i]; vec2 m=vec2(z.z-z.x,z.w-z.y)*.1;
    float on=smoothstep(z.x-m.x,z.x+m.x,s.x)*(1.-smoothstep(z.z-m.x,z.z+m.x,s.x))*smoothstep(z.y-m.y,z.y+m.y,s.y)*(1.-smoothstep(z.w-m.y,z.w+m.y,s.y));
    vec3 d=o-uSkinAt[i].xyz; float q=d.x*d.x/(uSkinAt[i].w*uSkinAt[i].w)+dot(d.yz,d.yz)/(uSkinReach[i]*uSkinReach[i]);
    w=max(w,on*(1.-smoothstep(1.,2.25,q)));
  }
  return w*skinHue(o);
}
void main(){
  vec2 at=uTile.xy+vUv*uTile.zw;
  vec3 c=early(pre(texture(uTex,vUv).rgb));
  float i0=gam(dot(c,uLuma)); vec4 ab=texture(uGuide,at);
  c=tones(c,clamp(ab.x*i0+ab.y,0.,1.));
  // 9 Dehaze: what reached the camera was scene × t + air × (1 − t). Solve for the scene; to the left, add air.
  if(uHaze!=0.){
    vec4 sky=texture(uAir,vec2(.5)); vec3 a=tones(sky.rgb,gam(dot(sky.rgb,uLuma))); vec2 q=texture(uHazeMap,at).xy;
    // No place is hazier than its own darkest channel allows: more would take away light the scene behind never had.
    // Where an edge mixes a dark and a bright surface, that is what keeps the mixed pixels from going black.
    float d=clamp(q.x*i0+q.y,0.,1.); if(uHaze>0.) d=min(d,lo3(c/max(a,.05)));
    float t=veil(d,uHaze);
    c=uHaze>0. ? expo(max((c-a)/t+a,0.),sky.a) : mix(a,c,t);
  }
  vec3 g=toGam(c); g=clamp(g/max(1.,hi3(g)),0.,1.);
  // 10 Clarity: local contrast, most in the midtones, and held back where it is already strong
  if(uClar!=0.){
    float i=gam(dot(toLin(g),uLuma)), m=2.*i-1., w=1.-m*m*m*m, d=i0-(ab.z*i0+ab.w); d/=1.+3.5*abs(d);
    float n=clamp(i+uClar*(uClar>0.?1.75:.95)*d*w,0.,1.); g*=n/max(i,.004); g/=max(1.,hi3(g));
  }
  // 11 Curve: the main one keeps hues like the other tone tools, then red, green and blue each have their own
  if(uCurveOn){
    float lo=lo3(g), hi=hi3(g); g=ends(g,lo,hi,texture(uCurve,vec2((lo*255.+.5)/256.,.5)).a,texture(uCurve,vec2((hi*255.+.5)/256.,.5)).a);
    vec3 p=(g*255.+.5)/256.; g=vec3(texture(uCurve,vec2(p.r,.5)).r,texture(uCurve,vec2(p.g,.5)).g,texture(uCurve,vec2(p.b,.5)).b);
  }
  // 12–14 in OKLab, where equal steps look equal
  if(uLabOn){
    vec3 was=toLin(g), lab=LAB*cbrt3(uToLms*was);
    float C=length(lab.yz), h=C>1e-5?atan(lab.z,lab.y):0.; if(h<0.) h+=TAU;
    // A band's lightness is more or less light on that colour, so black stays black and the colour keeps its strength
    if(uMixOn){ vec3 m=texture(uMixer,vec2(h/TAU,.5)).rgb; float k=smoothstep(.008,.05,C), z=exp2(m.z*smoothstep(.015,.13,C)); h+=m.x*k; C*=mix(1.,m.y,k)*z; lab.x*=z; }
    float L=lab.x, hd=degrees(h);
    float skin=smoothstep(16.,40.,hd)*(1.-smoothstep(80.,100.,hd))*smoothstep(.002,.012,C)*(1.-smoothstep(.15,.21,C))*smoothstep(.10,.22,L);   // every skin, from the lightest to the darkest
    C*=uSat<0.?1.+uSat:1.+uSat*.9;
    if(uVib!=0.) C*=1.+uVib*(uVib>0.? .95*(1.-smoothstep(.02,.22,C))*(1.-.55*skin) : .45+.4*(1.-smoothstep(.02,.22,C)));
    // Skin tone and Blue tone make just those colours more or less vivid, the way Google Photos' sliders do. Lightness
    // and hue stay where they are, so neither one darkens the picture. Skin that is already vivid gets less, so it never turns orange.
    if(uSkin!=0.){ float k=uSkin*people(at); C*=k>0.?1.+.62*k*(1.-.55*smoothstep(.07,.17,C)):1.+.68*k; }
    // Blues reach from teal water (205°) through every sky (250–260°), and stop before lavender (294°)
    if(uBlue!=0.){ float k=uBlue*smoothstep(188.,214.,hd)*(1.-smoothstep(266.,290.,hd))*smoothstep(.012,.05,C); C*=k>0.?1.+.8*k:1.+.75*k; }
    // Grading. Shadows fade out and highlights fade in around the middle, Balance moves it, and Blending ([uBlendW], half
    // the width of each fade) says how far they reach into each other. Midtones are the hill between them, full at the
    // middle. All three weights come from the lightness the photo had before grading, so no part shifts another's reach.
    vec2 dir=C*vec2(cos(h),sin(h)); float x=clamp(L,0.,1.), mid=.55+uBal*.28;
    float zs=1.-smoothstep(mid-.05-uBlendW,mid-.05+uBlendW,x), zh=smoothstep(mid+.05-uBlendW,mid+.05+uBlendW,x);
    float far=(x-mid)/(uBlendW+.05), zm=max(1.-far*far,0.); zm*=zm;
    // Each part brighter or darker. Black and white stay put, and a colour keeps its strength
    float to=x+.45*dot(uZoneLight,vec3(zs,zm,zh))*x*(1.-x); if(L>0.) dir*=to/max(x,1e-4);
    // The tints: none in pure black or pure white. A tint is colour only. OKLab calls colours equally light that aren't
    // equally bright, so the brightness the pixel had without the tint is given back exactly.
    vec2 wash=smoothstep(0.,.16,x)*(1.-smoothstep(.94,1.,x))*(uShTint*zs+uMdTint*zm+uHiTint*zh);
    lab=vec3(to,dir+wash); bool tinted=dot(wash,wash)>0.; float y0=tinted?dot(max(light(vec3(to,dir)),0.),uLuma):0.;
    if(tinted) lab*=pow(clamp(y0/max(dot(max(light(lab),0.),uLuma),1e-5),.5,2.),1./3.);
    // Too vivid for the file: approach its edge gradually, at the same hue, so a vivid red dress keeps its folds
    vec3 r=light(lab); float r1=reach(uToFile*r);
    if(r1>.6){
      float r0=min(reach(uToFile*was),.985);
      if(r1>r0){ float x=(r1-r0)/(1.-r0), want=r0+(1.-r0)*x/sqrt(1.+x*x), s=1.;
        for(int i=0;i<3;i++){ s*=want/max(reach(uToFile*r),1e-4); r=light(vec3(lab.x,lab.yz*s)); } }
    }
    if(tinted) r*=clamp(y0/max(dot(max(r,0.),uLuma),1e-5),.8,1.25);      // and again once it fits the file
    g=toGam(clamp(r,0.,1.));
  }
  // 15 Fade: lifts the blacks on a soft curve, like an old print; the midtones hardly move
  if(uFade>0.) g=pow(pow(g,vec3(1.7))+pow(.148*uFade,1.7),vec3(1./1.7))*(1.-.07*uFade);
  // 16 Vignette: less light towards the corners of the cropped frame, as a lens does it
  if(uVig!=0.){ float f=smoothstep(.22,1.02,length((at-.5)*1.41421356)); g=toGam(expo(toLin(g),uVig*(uVig<0.?2.3:1.5)*f)); }
  o=vec4(clamp(g,0.,1.),1.);
}
"""

    /** Steps 17–19: sharpening, grain, the look's intensity, then the file's own colours and its 8 bits. */
    const val FINISH = HEAD + EARLY + """
uniform sampler2D uTex, uOrig; uniform vec4 uTile; uniform vec2 uPx; uniform vec2 uOut;
uniform float uSharp, uNoise, uGrain, uRough, uCellPx, uMix; uniform vec2 uCells; uniform bool uStyled, uBlend, uZebra;
uniform mat3 uToFile; uniform vec3 uFileLuma;
uvec2 pcg(uvec2 v){ v=v*1664525u+1013904223u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; return v; }
float rnd(ivec2 p){ return float(pcg(uvec2(p+32768)).x)/4294967295.; }
float bell(ivec2 p){ uvec2 r=pcg(uvec2(p+32768)); return float(r.x)/4294967295.+float(r.y)/4294967295.-1.; }
float noise(vec2 p){ vec2 c=floor(p), f=p-c; f=f*f*f*(f*(f*6.-15.)+10.); ivec2 i=ivec2(c);
  return mix(mix(bell(i),bell(i+ivec2(1,0)),f.x),mix(bell(i+ivec2(0,1)),bell(i+ivec2(1,1)),f.x),f.y); }
// Three layers turned against each other, so no direction shows; its spread is 1. Cells close to a pixel would line up
// with the pixel grid, so those fade into noise drawn per pixel, which has no direction at all.
float grain0(vec2 p){ return (noise(mat2(.966,.259,-.259,.966)*p)+noise(mat2(.707,.707,-.707,.707)*p*1.07+71.)+noise(mat2(.259,.966,-.966,.259)*p*.94+193.))*1.86; }
// Anything the file can't hold eases towards grey of the same brightness
float grain(vec2 p, float cell, float seed){ float k=smoothstep(1.3,2.6,cell); return k>.99 ? grain0(p) : mix(bell(ivec2(gl_FragCoord.xy)+ivec2(seed*977.,seed*131.))*2.45,grain0(p),k); }
vec3 intoGamut(vec3 c){
  float y=clamp(dot(c,uFileLuma),0.,1.), lo=lo3(c), hi=hi3(c), t=1.;
  if(lo<0.) t=min(t,y/max(y-lo,1e-6)); if(hi>1.) t=min(t,(1.-y)/max(hi-y,1e-6));
  return clamp(vec3(y)+(c-y)*t,0.,1.);
}
vec3 px(vec2 p){ vec3 t=texture(uTex,p).rgb; return uStyled?t:toGam(pre(t)); }
void main(){
  vec3 g=px(vUv);
  // 17 Sharpen: only where there is more going on than noise. An edge gets steeper but never goes past the brightest or
  // darkest pixel around it, so no light or dark line is drawn beside it
  if(uSharp>0.){
    float s=0., n=0., lo=9., hi=-9., me=dot(g,uLuma);
    for(int j=-2;j<=2;j++) for(int i=-2;i<=2;i++){ if(abs(i)+abs(j)>3) continue; float y=dot(px(vUv+vec2(i,j)*uPx),uLuma), w=exp(-float(i*i+j*j)/.9); s+=y*w; n+=w; lo=min(lo,y); hi=max(hi,y); }
    float busy=smoothstep(3.2*uNoise,8.*uNoise,hi-lo), to=me+(me-s/n)*uSharp*busy;
    g=clamp(g+clamp(to,lo,hi)-me,0.,1.);
  }
  vec2 at=uTile.xy+vUv*uTile.zw;
  // 18 Grain: cells finer than a pixel average out, as they would in a print
  if(uGrain>0.){
    vec2 p=at*uCells; float i=dot(g,uLuma); vec3 w=vec3(1.-.45*uRough,.75*uRough,.55*uRough); w/=length(w);
    float n=grain(p,uCellPx,1.)*w.x*min(uCellPx,1.)+grain(p*2.17+57.,uCellPx/2.17,2.)*w.y*min(uCellPx/2.17,1.)+grain(p*.43+113.,uCellPx/.43,3.)*w.z*min(uCellPx/.43,1.);
    g=clamp(g+n*uGrain*(.25+.75*4.*i*(1.-i)),0.,1.);
  }
  if(uBlend) g=mix(toGam(pre(texture(uOrig,vUv).rgb)),g,uMix);
  g=toGam(intoGamut(uToFile*toLin(g)));
  // Half a step of noise, so smooth skies don't band in 8 bits
  g+=(rnd(ivec2(at*uOut))-.5)/255.;
  g=clamp(g,0.,1.);
  // While a light slider is held, the preview marks what is pushed to white with dark stripes and what is pushed to
  // black with light ones, as cameras do: no colour, so the interface stays grey. Never in a saved copy. White and black
  // are the analysis's own limits for clipped (edit/Analysis.kt).
  if(uZebra){
    vec2 q=at*uOut; float s=step(.5,fract((q.x+q.y)/(max(uOut.x,uOut.y)/96.))), y=dot(g,uLuma);
    if(y>.9902) g=mix(g,vec3(.1),.85*s); else if(y<.0098) g=mix(g,vec3(.9),.6*s);
  }
  o=vec4(g,1.);
}
"""
}
