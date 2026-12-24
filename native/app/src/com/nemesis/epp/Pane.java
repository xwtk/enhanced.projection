package com.nemesis.epp;

import android.view.View;
import android.widget.ListView;

/** What a section shows: its layout under the title bar, and what stands beside its title. */
abstract class Pane {
    final MainActivity a;
    /** From its layouts when it is first shown, and new ones for day or night. */
    View view, tools;
    ListView list;

    Pane(MainActivity a) {
        this.a = a;
    }

    abstract CharSequence title();

    /** Its layout. */
    abstract int body();

    /** The layout beside the title. */
    abstract int bar();

    /** view and tools are new. */
    abstract void bind();

    /** The recorded logs changed. */
    abstract void changed();

    /** It is on screen from now on, or not any more. */
    abstract void front(boolean on);
}
