package com.example.parsecdemo;

/** Color pairs for the two folds of the console background. */
enum MenuTheme {
    OCEAN("Ocean",0xff166aff,0xff60e8ff),
    AURORA("Aurora",0xff047f9c,0xff55ffd5),
    IRIS("Iris",0xff7442f2,0xffe3a6ff),
    ROSE("Rose",0xffc32c79,0xffffb1a9),
    EMBER("Ember",0xffdf461d,0xffffcf71),
    ICE("Glacier",0xff538cbd,0xffd0fbff),
    GRAPHITE("Graphite",0xff525c74,0xffe6eaf6);

    final String label;
    final int deep,light;
    MenuTheme(String label,int deep,int light) {
        this.label=label;this.deep=deep;this.light=light;
    }
}
