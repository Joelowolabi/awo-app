package app.awo.engine

/**
 * Portrait blur's shaders. Preview and export run exactly this code.
 *
 * Depth is the depth map's inverse depth, 1 nearest. A point blurs into a disc of radius uR · max(|d − uF| − uRange, 0)
 * pixels, the thin-lens rule, held to what the Depth control allows (edit/Portrait.kt, Lens). The work is split in three layers, as Google's Portrait renderer and
 * Unreal's depth of field split it: what lies behind the focus, what lies in front of it, and the sharp middle at full
 * size. The two blurred layers are gathered on a copy K times smaller. Everything is light (linear Display P3).
 */
internal object PortraitShaders {
    private const val HEAD = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2D;
in vec2 vUv;
uniform float uF, uRange, uR, uSlack, uCap;   // the last two are Depth: how much more is sharp, and the widest blur (0 for no limit)
float cocOf(float d){ float r=uR*max(abs(d-uF)-uRange-uSlack,0.); return uCap>0.?min(r,uCap):r; }
// The depth map is a few times smaller than the photo, and soft. Across the edge of something near in front of something
// further, plain interpolation passes through every depth between, the focus among them, and outlines the near thing
// sharply. Where the four texels around step from well in front of the sharp band to the band or behind it, the depth
// is the nearer end of the step. The subject's own edge, from the band to behind, keeps its soft depth: the matte draws it.
float depthAt(sampler2D dep, vec2 s){
  vec2 sz=vec2(textureSize(dep,0)); vec2 p=s*sz-.5, f=fract(p); ivec2 i=ivec2(floor(p)), top=ivec2(sz)-1;
  float a=texelFetch(dep,clamp(i,ivec2(0),top),0).r, b=texelFetch(dep,clamp(i+ivec2(1,0),ivec2(0),top),0).r,
        c=texelFetch(dep,clamp(i+ivec2(0,1),ivec2(0),top),0).r, e=texelFetch(dep,clamp(i+ivec2(1,1),ivec2(0),top),0).r;
  float d=mix(mix(a,b,f.x),mix(c,e,f.x),f.y), lo=min(min(a,b),min(c,e)), up=max(max(a,b),max(c,e));
  return up>uF+2.*uRange&&lo<uF+uRange?(d-lo<up-d?lo:up):d;
}
// Across the subject's own edge, depthAt passes through every depth between the subject and what lies behind it, and the
// subject's outline, coarser than the photo, often reaches a little past it: a ring of background next to no blur, a
// sharp line round the subject. Within two texels of something well behind, a pixel the colours say is background
// (mBack) is that background, and blurs as it does. Ground at the feet has nothing well behind it, and keeps its depth
float blurDepth(sampler2D dep, vec2 s){
  float d=depthAt(dep,s); if(d<uF-uRange||d>uF+2.*uRange) return d;
  vec2 q=2./vec2(textureSize(dep,0)); float lo=d;
  for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++) lo=min(lo,texture(dep,s+vec2(i,j)*q).r);
  return lo<uF-uRange&&d-lo>2.*uRange?lo:d;
}
// Within two texels of something well in front of the sharp band, the photo's own edge of that thing may lie anywhere:
// a pixel there may wear its colour, so it is no sure sample of what lies behind. That matters once the thing's blur is
// wider than the layers' pixels [k]; a thing barely blurred keeps its edge, and what is beside it stays as it is
float besideFront(sampler2D dep, vec2 s, float k){ vec2 q=1.5/vec2(textureSize(dep,0)); float m=0.;
  for(int j=-1;j<=1;j+=2) for(int i=-1;i<=1;i+=2) m=max(m,texture(dep,s+vec2(i,j)*q).r);
  return m>uF+2.*uRange?smoothstep(k*.5,k,cocOf(m)):0.; }
const float GA=2.39996323, PI=3.14159265;
// Points spread evenly over a disc of radius 1, each standing for the same area
vec2 spiral(int i,int n){ float k=sqrt((float(i)+.5)/float(n)); float a=float(i)*GA; return k*vec2(cos(a),sin(a)); }
vec3 toLin(vec3 c){ return mix(c/12.92, pow((max(c,0.)+.055)/1.055, vec3(2.4)), step(.04045,c)); }
vec3 toGam(vec3 c){ c=max(c,0.); return mix(c*12.92, 1.055*pow(c,vec3(1./2.4))-.055, step(.0031308,c)); }
// A light source the camera clipped: bright in every colour, not only its strongest. Skin that clips in red alone stays skin.
float clipped(vec3 file, vec3 luma){ return smoothstep(.92,.99,dot(file,luma)); }
"""

    /**
     * The matte: 1 where the subject is, soft in the hair. The depth map is about a third of the photo's size and has no
     * single hairs, so near the subject's edge each pixel is read as a mix of the subject's colour [uPF] and the
     * background's [uPB] around it, both estimated from pixels the depth is sure of (colour-line matting, after Gastal and
     * Oliveira). [uTri]: r sure subject, g sure background, b the subject's depth band softened, a small clipped spots.
     * [uKeep] keeps only what hangs together with the subject (edit/Portrait.kt, Connect).
     * [uNet]: a person's edge as MODNet draws it (edit/Edge.kt), in green how far it is to be believed there, and in
     * blue where the photo has fine lines, as loose hair is.
     */
    private const val MATTE = """
uniform sampler2D uPF, uPB, uTri, uKeep, uNet; uniform float uSpread; uniform bool uKeepOn;
const float OFF_LO=.5, OFF_HI=1.;
float mBack;    // how surely the colours tell the pixel's background from its subject
float matte(vec3 c, vec2 s, float d, out vec3 fg){
  vec4 t=texture(uTri,s); vec3 F=texture(uPF,s).rgb, B=texture(uPB,s).rgb, e=F-B; float den=dot(e,e);
  float p=dot(c-B,e)/max(den,1e-8), a=clamp(p,0.,1.);
  // A colour far off the line from one to the other is no mix of the two: the pair doesn't explain it. Past either end of
  // the line it is explained: the light rim a camera leaves round a dark edge is brighter than the sky behind it, and is
  // sky; a hand paler than the hair beside it is subject. Left to the depth, that rim was kept as a line round the subject
  // Only a lighter rim: a strap darker than all around it is a thing of its own, not the sky's edge
  float lo=c.g>B.g?-3.:0., miss=length(c-B-clamp(p,lo,4.)*e), off=miss/max(sqrt(den),.02), told=clamp((sqrt(den)-.02)/.06,0.,1.)*(1.-smoothstep(OFF_LO,OFF_HI,off));
  a=clamp((a-.1)/.9,0.,1.);                               // the background's own texture reads as faint cover
  a=mix(t.b,a,told);   // colours too alike, or unexplained: the depth decides
  // Hair and skin: a model that has seen many people knows better than their colours. But it cuts loose strands short:
  // one that stands out clearly from what is right around it stays (measured: hair error .246 without this, .180 before
  // the model). A flat dark patch above the hair is no strand, whatever lamp is behind it
  vec3 n=texture(uNet,s).rgb; n.g*=1.-n.b*smoothstep(.35,.7,a)*smoothstep(.1,.25,sqrt(den))*told*(1.-smoothstep(.2,.45,off))*(1.-n.r); a=mix(a,n.r,n.g);
  a=t.r>.5?1.:t.g>.5?0.:a;
  // Against the light itself too: beside a bright hand, a dark strap is close to the sky only by comparison
  mBack=t.r>.5?0.:t.g>.5?1.:told*(1.-smoothstep(.3,.6,off))*(1.-smoothstep(.15,.35,miss/(length(c)+length(B)+.01)));
  if(t.r<=.5&&t.g<=.5) mBack=mix(mBack,1.-smoothstep(.05,.3,n.r),n.g);
  a*=1.-clamp((d-(uF+uRange))/(.04*uSpread),0.,1.);       // never what lies in front of the subject
  // What hangs together with nothing isn't cut out, but it isn't background either: a thin arm the outline has and the
  // matte lost, or half lost, keeps its depth, and with it its sharpness.
  // So does a pixel that may well be mostly subject: taken for background, it bit into a forehead's edge
  float kept=uKeepOn?texture(uKeep,s).r:1.; a*=kept; if(t.g<=.5) mBack*=mix(mix(1.-smoothstep(.02,.15,p),1.-smoothstep(.2,.4,p),smoothstep(.9,1.,kept)),1.,n.g);
  // The subject's own colour where it covers enough of the pixel; the estimate from around it where it covers little
  vec3 own=max((c-(1.-a)*B)/max(a,.05),0.);
  fg=mix(F,own,clamp((a-.3)/.5,0.,1.));
  return a;
}
"""

    // ---- Once per photo and focus, on the upright photo at most 1536 px long ([ms]) and half that ([ts])

    /**
     * The subject's depth band, and where the photo is clipped at white. Where something near meets something far, the
     * depth map, smaller and softer than the photo, passes through the subject's depth on the way: a thin false ring
     * of subject around a leaf in front. A pixel right beside anything nearer than the subject is not counted.
     * [uPiece], when [uHasPiece]: the tapped person, a little inside their outline (edit/Subject.kt, core), all of whom
     * is subject whatever the depth says of their hair or a hand. [uOnlyPiece]: the subject was found or drawn whole
     * (edit/Cut.kt), so the outline alone says what it is, and the ground at its feet, at the same depth, is not it.
     */
    const val BAND = HEAD + """
uniform sampler2D uLin, uDep, uPiece; uniform float uBandW; uniform bool uHasPiece, uOnlyPiece; uniform mat3 uToFile; uniform vec3 uFileLuma; out vec4 o;
void main(){
  float d=depthAt(uDep,vUv), m=0.; vec2 q=1.5/vec2(textureSize(uDep,0));
  for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++) m=max(m,texture(uDep,vUv+vec2(i,j)*q).r);
  float band=!uOnlyPiece&&abs(d-uF)<uBandW&&m<uF+uBandW?1.:0.; if(uHasPiece) band=max(band,step(.5,texture(uPiece,vUv).r));
  vec3 c=texture(uLin,vUv).rgb; o=vec4(band,clipped(uToFile*c,uFileLuma),dot(uToFile*c,uFileLuma),1.);
}
"""

    /** The least or the most within [uN] pixels, one direction at a time: shrinks or grows the band. */
    const val MINMAX = HEAD + """
uniform sampler2D uTex; uniform vec2 uDir; uniform int uN; uniform bool uMax; out vec4 o;
void main(){ float m=uMax?0.:1.; for(int i=-uN;i<=uN;i++){ float v=texture(uTex,vUv+uDir*float(i)).r; m=uMax?max(m,v):min(m,v); } o=vec4(m,0.,0.,1.); }
"""

    /**
     * The subject's colour, learnt again: the first guess spreads the face's colour outwards, but hair is its own
     * colour. Where the first matte is sure a pixel is mostly subject, its own colour is kept, to be spread by push-pull
     * in place of the first guess (measured: the hair's error from 6.0 to 5.0 against the true blur).
     */
    const val REFINE = HEAD + MATTE + """
uniform sampler2D uLin, uDep; out vec4 o;
void main(){ vec3 fg; vec3 c=texture(uLin,vUv).rgb; float a=matte(c,vUv,depthAt(uDep,vUv),fg); vec4 t=texture(uTri,vUv);
  o=t.r>.5?vec4(c,1.):vec4(fg,smoothstep(.5,.85,a)*step(.5,1.-t.g)); }
"""

    /**
     * Sure subject: the band, shrunk. Sure background: further from the band than hair reaches. Between them the matte
     * decides. Small clipped spots (lamps, glints) are told from large blown areas (a white sky) by how much of their
     * surroundings is clipped too.
     */
    const val TRI = HEAD + """
uniform sampler2D uEro, uDil, uSoft; out vec4 o;
void main(){ vec3 s=texture(uSoft,vUv).rgb;
  // The rim of a blown sky has little clipped right around it, like a lamp; a step further in it is all clipped. Looked
  // for in a ring about three widths of the softening away (Engine.kt softens by .0045 of the long side). And a lamp
  // stands in something darker: where all around is bright too, it is a glowing sky
  vec2 sz=vec2(textureSize(uSoft,0)), px=.0135*max(sz.x,sz.y)/sz; float w=s.y;
  for(int i=0;i<12;i++){ float a=float(i)*PI/6.; w=max(w,texture(uSoft,vUv+(i%2==0?1.:.55)*px*vec2(cos(a),sin(a))).g); }
  o=vec4(texture(uEro,vUv).r,1.-texture(uDil,vUv).r,s.x,clamp(1.-(w-.1)/.3,0.,1.)*(1.-smoothstep(.55,.8,s.z))); }
"""

    /** Colours where the trimap is sure, to be spread into the rest by push-pull. */
    /**
     * The subject's and the background's colours near the edge, chosen for each pixel from candidates rather than taken
     * from the nearest sure pixels alone (after Gastal and Oliveira's shared sampling). Beside a cheek the nearest sure
     * subject is skin, so dark hair there read as background, and background paler than its surroundings read as subject.
     * Along eight rays, every sure subject pixel met is tried with the first sure background of each ray; the pairs that
     * explain this pixel's colour as a mix of the two, and lie nearest, are averaged: a soft minimum, so that neighbouring
     * pixels choose alike. [uPF], [uPB]: the estimates from around (push-pull), candidates too. [uFore]: write the subject's
     * colour, else the background's.
     */
    const val PAIRS = HEAD + """
uniform sampler2D uLin, uTri, uPF, uPB; uniform bool uFore; out vec4 o;
const int RAYS=8, STEPS=16; const float GROWTH=1.32, TAU=.004, FAR=.02;
float miss(vec3 c, vec3 F, vec3 B){ vec3 e=F-B; float den=dot(e,e); if(den<1e-4) return 1.;
  return length(c-mix(B,F,clamp(dot(c-B,e)/den,0.,1.))); }
bool inside(vec2 p){ return all(greaterThanEqual(p,vec2(0.)))&&all(lessThanEqual(p,vec2(1.))); }
// A candidate's colour averaged over 4 × 4 pixels: single pixels of a patterned shirt, dark and light, could explain any
// grey of the rock behind it as a mix of the two
vec3 near4(sampler2D t, vec2 p, vec2 px){ return .25*(texture(t,p+px*vec2(-1,-1)).rgb+texture(t,p+px*vec2(1,-1)).rgb+texture(t,p+px*vec2(-1,1)).rgb+texture(t,p+px*vec2(1,1)).rgb); }
void main(){
  vec4 t=texture(uTri,vUv); vec3 F0=texture(uPF,vUv).rgb, B0=texture(uPB,vUv).rgb;
  if(t.r>.5||t.g>.5){ o=vec4(uFore?F0:B0,1.); return; }
  vec2 sz=vec2(textureSize(uTri,0)); float side=max(sz.x,sz.y); vec3 c=texture(uLin,vUv).rgb;
  vec3 B[RAYS+1]; float bd[RAYS+1]; B[0]=B0; bd[0]=0.;
  for(int i=0;i<RAYS;i++){
    float an=(float(i)+.5)*2.*PI/float(RAYS); vec2 dir=vec2(cos(an),sin(an))/sz; float r=2.; B[i+1]=B0; bd[i+1]=0.;
    for(int k=0;k<STEPS;k++){ vec2 at=vUv+dir*r; if(!inside(at)) break;
      if(texture(uTri,at).g>.5){ B[i+1]=near4(uPB,at,1./sz); bd[i+1]=r/side; break; } r*=GROWTH; }
  }
  float m=1e4, sw=0.; vec3 sF=vec3(0.), sB=vec3(0.);
  for(int i=-1;i<RAYS;i++){
    float an=(float(i)+.5)*2.*PI/float(RAYS); vec2 dir=vec2(cos(an),sin(an))/sz; float r=2.;
    for(int k=0;k<STEPS;k++){
      vec3 F; float fd;
      if(i<0){ if(k>0) break; F=F0; fd=0.; }
      else { vec2 at=vUv+dir*r; fd=r/side; r*=GROWTH; if(!inside(at)) break; vec4 q=texture(uTri,at);
        if(q.g>.5) break;                                   // past the background, the subject is someone else
        if(q.r<=.5) continue; F=near4(uPF,at,1./sz); }
      for(int j=0;j<=RAYS;j++){
        float cost=miss(c,F,B[j])+FAR*(fd+bd[j]);
        if(cost<m){ float s=exp((cost-m)/TAU); sF*=s; sB*=s; sw*=s; m=cost; }
        float w=exp((m-cost)/TAU); sF+=w*F; sB+=w*B[j]; sw+=w;
      }
    }
  }
  o=vec4(uFore?sF/sw:sB/sw,1.);
}
"""
    const val SEED = HEAD + """
uniform sampler2D uLin, uTri; uniform bool uFore; out vec4 o;
void main(){ vec4 t=texture(uTri,vUv); o=vec4(texture(uLin,vUv).rgb,step(.5,uFore?t.r:t.g)); }
"""

    /** Push-pull, down: half the size, colour averaged where there is any. */
    const val HALF = HEAD + """
uniform sampler2D uTex; out vec4 o;
void main(){ ivec2 p=ivec2(gl_FragCoord.xy)*2; ivec2 sz=textureSize(uTex,0)-1; vec3 s=vec3(0.); float a=0.;
  for(int y=0;y<2;y++) for(int x=0;x<2;x++){ vec4 c=texelFetch(uTex,min(p+ivec2(x,y),sz),0); s+=c.rgb*c.a; a+=c.a; }
  o=vec4(a>0.?s/a:vec3(0.),a/4.); }
"""

    /** Push-pull, up: where a level has little, the coarser level fills it. */
    const val FILL = HEAD + """
uniform sampler2D uTex, uCoarse; out vec4 o;
void main(){ vec4 c=texture(uTex,vUv); vec4 f=texture(uCoarse,vUv); o=vec4(mix(f.rgb,c.rgb,clamp(c.a*4.,0.,1.)),max(c.a,f.a)); }
"""

    /** The matte before the CPU keeps what hangs together: alpha in red, sure subject in green, the depth's own say in blue, or a
     * person's edge where that is believed: it sees a sleeve or the top of a head the depth map misses. Read back. */
    const val ALPHA = HEAD + MATTE + """
uniform sampler2D uLin, uDep; out vec4 o;
void main(){ vec3 fg; float d=depthAt(uDep,vUv); vec4 t=texture(uTri,vUv); o=vec4(matte(texture(uLin,vUv).rgb,vUv,d,fg),step(.5,t.r),max(t.b,texture(uNet,vUv).r*texture(uNet,vUv).g),1.); }
"""

    // ---- Once per picture drawn: the layers, K times smaller, over the whole output

    /**
     * Each block of K × K output pixels, from 16 samples of the photo: the far layer (behind the focus, without the
     * subject, light premultiplied by how much of the block it covers), the near layer (in front), what lies behind the
     * near layer, and the two layers' depths, premultiplied the same way so smaller copies of them stay right.
     * Clipped small spots get back some of the light the file couldn't hold, but only where they will be blurred.
     */
    const val DOWN = HEAD + MATTE + """
uniform sampler2D uSrc, uDep; uniform mat3 uGeo, uIn, uToFile; uniform vec3 uFileLuma; uniform vec2 uOut; uniform int uK; uniform float uLod, uBoost;
layout(location=0) out vec4 oFar; layout(location=1) out vec4 oNear; layout(location=2) out vec4 oBack; layout(location=3) out vec4 oDep;
void main(){
  vec2 base=floor(gl_FragCoord.xy)*float(uK); vec3 sf=vec3(0.), sn=vec3(0.), sb=vec3(0.); float af=0., an=0., ab=0., df=0., dn=0.;
  for(int y=0;y<4;y++) for(int x=0;x<4;x++){
    vec2 at=(base+(vec2(x,y)+.5)*float(uK)*.25)/uOut; vec2 s=clamp((uGeo*vec3(at,1.)).xy,0.,1.);
    vec3 c=uIn*textureLod(uSrc,s,uLod).rgb; float d=depthAt(uDep,s);
    vec3 fg; float m=matte(c,s,d,fg); if(mBack>.5) d=blurDepth(uDep,s); float r=cocOf(d);
    c*=1.+uBoost*clipped(uToFile*c,uFileLuma)*texture(uTri,s).a*smoothstep(1.,3.,r);
    float wn=d>uF+uRange?1.:0., sure=wn>0.?1.:1.-besideFront(uDep,s,float(uK));
    float behind=d<uF-uRange?sure:0., clean=(1.-m)*(1.-m), wf=behind*(1.-m)*clean, wb=(1.-wn)*sure;
    // A pixel that is partly hair gives the far layer only its background's share of light, not the hair's
    // The more of the subject in it, the less it counts: what the matte misjudged there is the subject's colour, which,
    // blurred outwards, drew a pale or dark glow round it
    sf+=max(c-m*fg,0.)*behind*clean; af+=wf; df+=d*wf; sn+=c*wn; an+=wn; dn+=d*wn; sb+=c*wb; ab+=wb;
  }
  oFar=vec4(sf,af)/16.; oNear=vec4(sn,an)/16.; oBack=vec4(ab>0.?sb/ab:vec3(0.),ab/16.); oDep=vec4(df/16.,dn/16.,0.,1.);
}
"""

    /** The widest blur in each 16 × 16 block of a layer: how far its gather has to look. */
    const val TILE = HEAD + """
uniform sampler2D uDep, uLay; uniform int uSel; out vec4 o;
void main(){ ivec2 p=ivec2(gl_FragCoord.xy)*16; ivec2 sz=textureSize(uLay,0)-1; float m=0.;
  for(int y=0;y<16;y++) for(int x=0;x<16;x++){ ivec2 q=min(p+ivec2(x,y),sz); float a=texelFetch(uLay,q,0).a; if(a<=0.) continue;
    vec4 t=texelFetch(uDep,q,0); m=max(m,cocOf((uSel==0?t.r:t.g)/a)); }
  o=vec4(m); }
"""

    /** ...grown by as many blocks as the widest blur can reach. */
    const val GROW = HEAD + """
uniform sampler2D uTex; uniform int uN; out vec4 o;
void main(){ ivec2 p=ivec2(gl_FragCoord.xy); ivec2 sz=textureSize(uTex,0)-1; float m=0.;
  for(int y=-uN;y<=uN;y++) for(int x=-uN;x<=uN;x++) m=max(m,texelFetch(uTex,clamp(p+ivec2(x,y),ivec2(0),sz),0).r);
  o=vec4(m); }
"""

    /**
     * Scatter as gather (Jimenez 2014): each pixel counts a neighbour only where the neighbour's own disc reaches it,
     * weighted by that disc's area, so light lands where a lens would put it. A neighbour behind never spreads further
     * than this pixel is blurred. More samples for wider blurs, read from a smoothed copy once they are far apart.
     * Far: the background as it would look with nothing in front, cover in alpha. Near: its light and cover as they are.
     */
    const val GATHER = HEAD + """
uniform sampler2D uLay, uLD, uTile; uniform vec2 uPx; uniform bool uFar; out vec4 o;
float dep(vec4 t, float a){ return (uFar?t.r:t.g)/max(a,1e-4); }
void main(){
  vec4 c0=textureLod(uLay,vUv,0.); float dc=dep(textureLod(uLD,vUv,0.),c0.a); float rc=c0.a>0.?cocOf(dc):1e4;   // a hole has no blur of its own
  float ext=texelFetch(uTile,ivec2(gl_FragCoord.xy)/16,0).r;
  if(ext<.5){ o=uFar?vec4(c0.a>0.?c0.rgb/c0.a:vec3(0.),c0.a):c0; return; }
  ext+=.5;    // a disc's soft rim reaches half a pixel past its radius: sampled too, its weights add up to one
  int n=int(clamp(PI*ext*ext/2.25,24.,256.)); float lod=max(0.,log2(ext*sqrt(PI/float(n))/1.5));
  float area=PI*ext*ext/float(n), w0=c0.a>0.?1./(PI*max(rc*rc,.25)):0.;
  vec4 s=c0*w0; float tot=w0;
  for(int i=0;i<n;i++){
    vec2 k=spiral(i,n); float rho=length(k)*ext; vec2 uv=vUv+k*ext*uPx; vec4 c=textureLod(uLay,uv,lod);
    if(c.a<=1e-4) continue;
    float ds=dep(textureLod(uLD,uv,lod),c.a), rs=cocOf(ds); if(ds<dc) rs=min(rs,rc);
    float w=clamp(rs-rho+.5,0.,1.)*area/(PI*max(rs*rs,.25)); s+=c*w; tot+=w;
  }
  o=uFar?vec4(s.a>1e-5?s.rgb/s.a:vec3(0.),min(s.a/max(tot,1e-6),1.)):s/max(s.a,1.);   // more than full cover is still full
}
"""

    // ---- Per tile, at full size

    /** The small blurs near the focus, up to K pixels, gathered the same way. The near layer draws its own light. */
    const val MID = HEAD + """
uniform sampler2D uImg, uDep, uTri; uniform mat3 uGeo, uToFile; uniform vec3 uFileLuma; uniform vec4 uTile; uniform vec2 uPx; uniform float uExt, uBoost; out vec4 o;
vec3 lit(vec3 c, float r, vec2 s){ return c*(1.+uBoost*clipped(uToFile*c,uFileLuma)*texture(uTri,s).a*smoothstep(1.,3.,r)); }
void main(){
  vec2 at=uTile.xy+vUv*uTile.zw; vec2 s=clamp((uGeo*vec3(at,1.)).xy,0.,1.);
  float dc=depthAt(uDep,s), rc=cocOf(dc); vec3 c0=texture(uImg,vUv).rgb;
  if(rc<.5){ o=vec4(c0,1.); return; }
  // Nothing that reaches this pixel is blurred more than it is: what lies behind is held to its blur, the rest is nearer the focus
  float ext=min(uExt,rc+.5), area=PI*ext*ext/24., w0=1./(PI*max(rc*rc,.25)); vec3 sum=lit(c0,rc,s)*w0; float tot=w0;
  for(int i=0;i<24;i++){
    vec2 k=spiral(i,24); float rho=length(k)*ext; vec2 off=k*ext*uPx; vec2 ss=clamp((uGeo*vec3(at+off*uTile.zw,1.)).xy,0.,1.);
    float ds=depthAt(uDep,ss), rs=cocOf(ds); if(ds>uF+uRange) continue;
    if(ds<=dc) rs=min(rs,rc);
    float w=clamp(rs-rho+.5,0.,1.)*area/(PI*max(rs*rs,.25)); sum+=lit(texture(uImg,vUv+off).rgb,rs,ss)*w; tot+=w;
  }
  o=vec4(sum/tot,1.);
}
"""

    /**
     * The layers laid back to front: what lies behind, the subject as photographed (the matte saying how much of each
     * pixel is the subject), and what lies in front, which softens over the subject. Blurring averages the photo's noise
     * away; as much is put back, in the encoded values where camera noise lives, so the blurred part keeps its grain.
     */
    const val COMPOSE = HEAD + MATTE + """
uniform sampler2D uImg, uDep, uMid, uFarF, uNearL, uBackF; uniform mat3 uGeo; uniform vec4 uTile; uniform vec2 uOut, uLowScale; uniform float uK, uNoise; out vec4 o;
uvec2 pcg(uvec2 v){ v=v*1664525u+1013904223u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; v.x+=v.y*1664525u; v.y+=v.x*1664525u; v^=v>>16u; return v; }
// Close to a bell curve, spread 1, the same at every pixel of the output however it is cut into tiles
float gauss(ivec2 p, int k){ uvec2 a=pcg(uvec2(p+32768)+uvec2(uint(k)*7919u,uint(k)*104729u)), b=pcg(a); return ((float(a.x)+float(a.y)+float(b.x)+float(b.y))/4294967295.-2.)*1.7320508; }
// Background or not, asked of the pixel (mBack, just worked out) and the eight around it, two pixels of the matte away:
// asked of each alone, single pixels in loose hair flipped to the background, dark flecks all along its edge
float backAround(vec2 at){
  float sum=mBack; vec3 no; vec2 px=2.*max(1.,max(uOut.x,uOut.y)/1536.)/uOut;
  for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){ if(i==0&&j==0) continue;
    vec2 a=at+vec2(i,j)*px, s=clamp((uGeo*vec3(a,1.)).xy,0.,1.); matte(texture(uImg,(a-uTile.xy)/uTile.zw).rgb,s,depthAt(uDep,s),no); sum+=mBack; }
  return smoothstep(.2,.7,sum/9.);
}
void main(){
  vec2 at=uTile.xy+vUv*uTile.zw; vec2 s=clamp((uGeo*vec3(at,1.)).xy,0.,1.); vec2 lu=at*uLowScale;
  vec3 c=texture(uImg,vUv).rgb; float d=depthAt(uDep,s);
  vec3 fg; float al=matte(c,s,d,fg); float dz=blurDepth(uDep,s);
  if(dz<d) d=mix(d,dz,backAround(at));
  float r=cocOf(d);
  vec3 mid=texture(uMid,vUv).rgb; vec4 far=texture(uFarF,lu), near=texture(uNearL,lu);
  // Beside something in front, the pixel may wear the near thing's colour: what lies behind comes from the layers
  float bf=d<=uF+uRange?besideFront(uDep,s,uK):0.;
  float t=d<uF-uRange?max(smoothstep(uK*.5,uK,r),bf):0.;
  // Under something in front lies the blurred background where there is any, the same as just beside it: with another there,
  // ground that runs towards the camera showed a thin line where it starts to count as in front
  vec3 b=d>uF+uRange?mix(texture(uBackF,lu).rgb,far.rgb,smoothstep(.0,.5,far.a)):d>=uF-uRange?mix(mid,texture(uBackF,lu).rgb,bf):mix(mid,far.rgb,t*step(.001,far.a));
  // Where what lies behind is hardly blurred, it is still the photo's own pixel, the subject in it: laying the subject
  // over that again counted it twice, a thin white or dark line all along the edge of the cut. There the photo stands
  float laid=d>uF+uRange?1.:max(smoothstep(.5,3.,r),bf);
  b=mix(c,fg*al+b*(1.-al),laid);
  vec3 res=near.rgb+(1.-near.a)*b;
  float re=r*(1.-al), left=1./clamp(PI*re*re,1.,128.), amt=uNoise*sqrt(1.-left);
  if(amt>0.){ ivec2 p=ivec2(at*uOut); vec3 n=vec3(gauss(p,1))+.5*vec3(gauss(p,2),gauss(p,3),gauss(p,4)); res=toLin(toGam(res)+n*amt); }
  // No brighter than the photo's own white: the light given back to a lamp makes its disc read as a lamp, and beside a
  // blown sky anything past white would show as a bright ring as soon as the photo is darkened
  // How much of it is the subject goes along, for an edit of one part (SPLIT)
  o=vec4(clamp(res,0.,1.),al);
}
"""

    // ---- An edit of one part of the photo (edit/Parts.kt), with or without the blur

    /** The photo as it is, with how much of each pixel is the subject. */
    const val COVER = HEAD + MATTE + """
uniform sampler2D uImg, uDep; uniform mat3 uGeo; uniform vec4 uTile; out vec4 o;
void main(){ vec2 s=clamp((uGeo*vec3(uTile.xy+vUv*uTile.zw,1.)).xy,0.,1.); vec3 c=texture(uImg,vUv).rgb, fg; o=vec4(c,matte(c,s,depthAt(uDep,s),fg)); }
"""

    /**
     * One part of the photo by itself. A pixel half hair, half sky is taken apart into the hair's colour and the sky's, so
     * that each gets its own part's tools: darkening the sky's half together with the hair's leaves a pale fringe. Laid
     * together again (JOIN) with nothing changed, the two give back the very same pixel.
     */
    const val SPLIT = HEAD + """
uniform sampler2D uImg, uPF, uPB; uniform mat3 uGeo; uniform vec4 uTile; uniform bool uFore; out vec4 o;
void main(){
  vec4 p=texture(uImg,vUv); float a=p.a; vec3 c=p.rgb; if(a<.002||a>.998){ o=vec4(c,1.); return; }
  vec2 s=clamp((uGeo*vec3(uTile.xy+vUv*uTile.zw,1.)).xy,0.,1.); vec3 F=texture(uPF,s).rgb, B=texture(uPB,s).rgb;
  vec3 f=mix(F,max((c-(1.-a)*B)/max(a,.05),0.),clamp((a-.3)/.5,0.,1.)), b=clamp((c-a*f)/(1.-a),0.,1.);
  o=vec4(uFore?max((c-(1.-a)*b)/a,0.):b,1.);
}
"""

    /** The two parts, each with its own tools on it, laid together as light. */
    const val JOIN = HEAD + """
uniform sampler2D uImg, uSub, uBack; out vec4 o;
void main(){ float a=texture(uImg,vUv).a; vec3 s=texture(uSub,vUv).rgb, b=texture(uBack,vUv).rgb; o=vec4(a<.002?b:a>.998?s:toGam(mix(toLin(b),toLin(s),a)),1.); }
"""
}
