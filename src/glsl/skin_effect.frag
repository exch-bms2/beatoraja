#ifdef GL_ES
precision mediump float;
#endif
varying vec4 v_color;
varying vec2 v_texCoords;
uniform sampler2D u_texture;
uniform sampler2D u_maskTexture;
uniform int u_filter, u_mask, u_invert, u_premultiplied;
uniform vec4 u_params, u_uv;
uniform vec2 u_pixel;
// Affine map from texture coordinates to the masked rectangle, 0 to 1 from its top left corner.
uniform vec3 u_maskX, u_maskY;

// Premultiply before averaging so transparent atlas texels do not create dark fringes.
vec4 sampleAt(vec2 uv) {
    vec2 lo = min(u_uv.xy, u_uv.zw) + 0.5*u_pixel;
    vec2 hi = max(u_uv.xy, u_uv.zw) - 0.5*u_pixel;
    vec4 c = texture2D(u_texture, clamp(uv, lo, max(lo,hi)));
    return u_premultiplied == 1 ? c : vec4(c.rgb*c.a, c.a);
}

void main() {
    vec2 uv = vec2(dot(u_maskX,vec3(v_texCoords,1.0)), dot(u_maskY,vec3(v_texCoords,1.0)));
    vec2 size = u_params.zw;
    vec2 p = abs(uv-0.5)*size;
    float small = min(size.x,size.y);
    float mask = 1.0;
    if (u_mask == 1) mask = step(length(p),0.5*small);
    if (u_mask == 2) mask = step(length(uv-0.5),0.5);
    if (u_mask == 3) {
        float radius = small*u_params.y;
        mask = step(length(max(p-0.5*size+radius,0.0)),radius);
    }
    if (u_mask == 4) mask = texture2D(u_maskTexture,uv).a;
    if (u_invert == 1) mask = 1.0-mask;
    vec4 c = sampleAt(v_texCoords);
    vec4 fx = c;
    if (u_filter == 1) fx.rgb = vec3(dot(c.rgb,vec3(0.299,0.587,0.114)));
    if (u_filter == 2) fx.rgb = vec3(c.a)-c.rgb;
    if (u_filter == 3) fx.rgb = min(vec3(c.a),vec3(
        dot(c.rgb,vec3(0.393,0.769,0.189)),dot(c.rgb,vec3(0.349,0.686,0.168)),
        dot(c.rgb,vec3(0.272,0.534,0.131))));
    if (u_filter == 4) {
        vec2 x = vec2(u_pixel.x,0.0), y = vec2(0.0,u_pixel.y);
        fx = (4.0*c + 2.0*(sampleAt(v_texCoords+x)+sampleAt(v_texCoords-x)
             +sampleAt(v_texCoords+y)+sampleAt(v_texCoords-y))
             +sampleAt(v_texCoords+x+y)+sampleAt(v_texCoords-x-y)
             +sampleAt(v_texCoords+x-y)+sampleAt(v_texCoords-x+y))/16.0;
    }
    gl_FragColor = mix(c,fx,u_params.x)*vec4(v_color.rgb,1.0)*(v_color.a*mask);
}
