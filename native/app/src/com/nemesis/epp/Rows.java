package com.nemesis.epp;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The adapter of the app's lists: a list of Row. */
final class Rows extends BaseAdapter implements AdapterView.OnItemClickListener {
    /** By Row's types */
    private static final int[] LAYOUTS = {R.layout.row, R.layout.row_head, R.layout.row_note, R.layout.row_group,
            R.layout.row_fact, R.layout.row_fact};
    private final Context c;
    private final LayoutInflater inf;
    private List<Row> rows = new ArrayList<Row>();
    private String looks = "";
    /** A finger is on the list (RowList), and what is to be shown after it. */
    private boolean held;
    private List<Row> late;

    Rows(Context c) {
        this.c = c;
        inf = LayoutInflater.from(c);
    }

    /** Draws the list again, where it is scrolled, only when something in it looks different. */
    void show(List<Row> next) {
        if (held) {
            late = next;
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Row r : next) sb.append(r.looks());
        rows = next;
        if (sb.toString().equals(looks)) return;
        looks = sb.toString();
        notifyDataSetChanged();
    }

    void hold(boolean on) {
        held = on;
        if (on || late == null) return;
        List<Row> next = late;
        late = null;
        show(next);
    }

    public int getCount() {
        return rows.size();
    }

    public Object getItem(int pos) {
        return rows.get(pos);
    }

    public long getItemId(int pos) {
        return pos;
    }

    @Override
    public int getViewTypeCount() {
        return LAYOUTS.length;
    }

    @Override
    public int getItemViewType(int pos) {
        return rows.get(pos).type;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int pos) {
        return pos >= 0 && pos < rows.size() && rows.get(pos).tap != null;
    }

    /** What a tap does shows at once. */
    public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
        if (!isEnabled(pos)) return;
        Runnable tap = rows.get(pos).tap;
        hold(false);
        tap.run();
    }

    public View getView(int pos, View v, ViewGroup parent) {
        Row r = rows.get(pos);
        if (v == null) {
            v = inf.inflate(LAYOUTS[r.type], parent, false);
            // A group has one line, under its last fact.
            boolean open = r.type == Row.GROUP || r.type == Row.FACT;
            v.setBackgroundDrawable(new Look.Glow(c, open ? 0 : R.color.line));
            if (r.type == Row.LAST) v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), Ui.dp(c, 16));
        }
        TextView title = (TextView) v.findViewById(R.id.row_title);
        title.setText(r.title);
        if (r.type == Row.ROW) row(v, r);
        else if (r.type == Row.GROUP) ((Dot) v.findViewById(R.id.row_dot)).level(r.level);
        else if (r.type >= Row.FACT) {
            title.setWidth(r.column);
            TextView value = (TextView) v.findViewById(R.id.row_summary);
            value.setText(r.summary);
            boolean bad = r.level == StatusPane.WARN || r.level == StatusPane.BAD;
            value.setTextColor(c.getResources().getColor(bad ? StatusPane.color(r.level) : R.color.sub));
        }
        return v;
    }

    private void row(View v, Row r) {
        Ui.say((TextView) v.findViewById(R.id.row_summary), r.summary);
        mark(v, R.id.row_box, r.box);
        mark(v, R.id.row_radio, r.radio);
        ImageView more = (ImageView) v.findViewById(R.id.row_more);
        more.setVisibility(r.more ? View.VISIBLE : View.GONE);
        if (r.more && more.getDrawable() == null)
            more.setImageDrawable(new Glyph(c, Glyph.MORE, 26, c.getResources().getColor(R.color.dim), 2));
    }

    private static void mark(View v, int id, Boolean on) {
        Mark m = (Mark) v.findViewById(id);
        m.setVisibility(on == null ? View.GONE : View.VISIBLE);
        if (on != null) m.on(on);
    }
}
