#ifdef GL_ES
#define LOWP lowp
precision mediump float;
#else
#define LOWP
#endif
varying LOWP vec4 v_color;
varying vec2 v_texCoords;
uniform sampler2D u_texture;

void main() {
    vec4 c4 = texture2D(u_texture, v_texCoords);
    // Movies are always opaque: ignore the alpha that decoded frames with an alpha channel carry.
    gl_FragColor = v_color * vec4(c4.b, c4.g, c4.r, 1.0);
}
