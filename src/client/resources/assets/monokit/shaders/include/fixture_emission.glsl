const float FIXTURE_LIGHT_GAIN = 2.0;

vec4 fixtureEmission(vec4 color) {
    return vec4(color.rgb * color.a * FIXTURE_LIGHT_GAIN, color.a);
}
