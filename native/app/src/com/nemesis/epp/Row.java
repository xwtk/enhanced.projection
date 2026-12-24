package com.nemesis.epp;

/** One line of Status's list (Rows). */
final class Row {
    /** The name of the groups under it; a group, its facts, the last of them. */
    static final int HEAD = 0, GROUP = 1, FACT = 2, LAST = 3;

    final int type;
    final CharSequence title, summary;
    /** One of StatusPane's levels: a group's dot, or the colour of a fact. */
    int level;
    /** How wide a fact's title is. */
    int column;

    private Row(int type, CharSequence title, CharSequence summary) {
        this.type = type;
        this.title = title;
        this.summary = summary;
    }

    static Row head(CharSequence title) {
        return new Row(HEAD, title, "");
    }

    static Row group(CharSequence name, int level) {
        Row r = new Row(GROUP, name, "");
        r.level = level;
        return r;
    }

    static Row fact(CharSequence label, CharSequence value, int level, int column, boolean last) {
        Row r = new Row(last ? LAST : FACT, label, value);
        r.level = level;
        r.column = column;
        return r;
    }

    /** All that shows, to tell whether a list has to be drawn again. */
    String looks() {
        return type + "|" + title + "|" + summary + "|" + level + " " + column + "\n";
    }
}
