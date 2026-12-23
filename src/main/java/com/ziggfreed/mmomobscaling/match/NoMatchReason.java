package com.ziggfreed.mmomobscaling.match;

/** Why the monsters of a place take no trained-fighter match ({@link LandMatches#whyNone}). */
public enum NoMatchReason {

    /** No match file is loaded and switched on. */
    FILE,

    /** The first table is still being worked out. */
    WAITING,

    /** There is no land here, or no file asks for a match in it. */
    LAND,

    /** The world's own rules switch off the grants the match answers. */
    WORLD,

    /** The talent trees could not be read, or none of their tracks grants a stat the match answers. */
    TREES
}
