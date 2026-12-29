package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Native password-card list with card and per-entry label reordering. */
public final class EntryAdapter extends RecyclerView.Adapter<EntryAdapter.Holder> {
    public interface Listener {
        void open(VaultEntry entry);
        void edit(VaultEntry entry);
        void delete(VaultEntry entry);
        void copy(String value, String label);
        void togglePassword(VaultEntry entry);
        void drag(Holder holder);
        boolean fieldOrderChanged(VaultEntry entry);
    }

    private final List<VaultEntry> items;
    private final Set<String> visiblePasswords;
    private final boolean dark;
    private final Listener listener;

    public EntryAdapter(List<VaultEntry> items, Set<String> visiblePasswords, boolean dark, Listener listener) {
        this.items = items;
        this.visiblePasswords = visiblePasswords;
        this.dark = dark;
        this.listener = listener;
    }

    public List<VaultEntry> getItems() {
        return items;
    }

    public void moveItem(int from, int to) {
        VaultEntry moved = items.remove(from);
        items.add(to, moved);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context context = parent.getContext();
        LinearLayout card = NativeUi.column(context);
        card.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) card.getLayoutParams();
        params.setMargins(NativeUi.dp(context, 2), 0, NativeUi.dp(context, 2), NativeUi.dp(context, 12));
        NativeUi.padding(context, card, 18, 16);
        card.setBackground(NativeUi.box(context, 20,
                NativeUi.color(context, dark, "#FFFFFF", "#111C33"),
                NativeUi.color(context, dark, "#BFDBFE", "#294466"), 1));
        return new Holder(card);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        VaultEntry entry = items.get(position);
        Context context = holder.card.getContext();
        holder.card.removeAllViews();
        int primary = NativeUi.color(context, dark, "#0F172A", "#E2E8F0");
        int muted = NativeUi.color(context, dark, "#64748B", "#94A3B8");
        int blue = NativeUi.color(context, dark, "#2563EB", "#60A5FA");

        TextView grip = NativeUi.text(context, "↕  Hold to reorder card", 12, muted);
        grip.setGravity(android.view.Gravity.CENTER_VERTICAL);
        grip.setLongClickable(true);
        grip.setOnLongClickListener(view -> {
            listener.drag(holder);
            return true;
        });
        holder.card.addView(grip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView site = NativeUi.text(context, entry.site, 20, primary);
        site.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        holder.card.addView(site);
        if (entry.url.length() > 0) holder.card.addView(NativeUi.text(context, entry.url, 13, muted));

        LinearLayout passwordBox = NativeUi.column(context);
        NativeUi.padding(context, passwordBox, 12, 10);
        passwordBox.setBackground(NativeUi.box(context, 14,
                NativeUi.color(context, dark, "#EFF6FF", "#111C33"),
                NativeUi.color(context, dark, "#BFDBFE", "#294466"), 1));
        passwordBox.addView(NativeUi.text(context, "PASSWORD", 11, muted));
        boolean visible = visiblePasswords.contains(entry.id);
        String displayed = visible ? entry.password : repeatDots(entry.password.length());
        TextView password = NativeUi.text(context, displayed, 16, primary);
        password.setTypeface(android.graphics.Typeface.MONOSPACE);
        passwordBox.addView(password);
        LinearLayout passwordActions = NativeUi.row(context);
        Button show = NativeUi.button(context, visible ? "Hide" : "Show", false, dark);
        show.setOnClickListener(view -> listener.togglePassword(entry));
        Button copy = NativeUi.button(context, "Copy", true, dark);
        copy.setOnClickListener(view -> listener.copy(entry.password, entry.site + " password"));
        passwordActions.addView(show);
        passwordActions.addView(copy);
        passwordBox.addView(passwordActions);
        holder.card.addView(passwordBox);

        if (!entry.fields.isEmpty()) {
            holder.card.addView(NativeUi.text(context, "Labels & details — hold a label to rearrange", 12, blue));
            RecyclerView fieldList = new RecyclerView(context);
            fieldList.setLayoutManager(new LinearLayoutManager(context));
            fieldList.setNestedScrollingEnabled(false);
            FieldAdapter fieldAdapter = new FieldAdapter(entry.fields, false, dark, new FieldAdapter.Listener() {
                @Override public void copy(String value, String label) { listener.copy(value, label); }
                @Override public void changed() {}
            });
            fieldList.setAdapter(fieldAdapter);
            final List<List<VaultEntry.Field>> orderBeforeDrag = new ArrayList<>();
            NativeReorder.attach(fieldList, fieldAdapter, new NativeReorder.Listener() {
                @Override public void onMove(int from, int to) {
                    if (orderBeforeDrag.isEmpty()) orderBeforeDrag.add(copyFields(entry.fields));
                    fieldAdapter.moveItem(from, to);
                }

                @Override public void onDrop() {
                    if (orderBeforeDrag.isEmpty()) return;
                    List<VaultEntry.Field> previous = orderBeforeDrag.remove(0);
                    if (!listener.fieldOrderChanged(entry)) {
                        entry.fields.clear();
                        entry.fields.addAll(previous);
                        fieldAdapter.notifyDataSetChanged();
                    }
                }
            });
            holder.card.addView(fieldList, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout actions = NativeUi.row(context);
        Button open = NativeUi.button(context, "Details", false, dark);
        open.setOnClickListener(view -> listener.open(entry));
        Button edit = NativeUi.button(context, "Edit", false, dark);
        edit.setOnClickListener(view -> listener.edit(entry));
        Button delete = NativeUi.button(context, "Delete", false, dark);
        delete.setTextColor(Color.parseColor(dark ? "#F87171" : "#DC2626"));
        delete.setOnClickListener(view -> listener.delete(entry));
        actions.addView(open);
        actions.addView(edit);
        actions.addView(delete);
        holder.card.addView(actions);
        holder.card.setOnClickListener(view -> listener.open(entry));
    }

    private static List<VaultEntry.Field> copyFields(List<VaultEntry.Field> source) {
        List<VaultEntry.Field> result = new ArrayList<>();
        for (VaultEntry.Field field : source) result.add(new VaultEntry.Field(field.label, field.value));
        return result;
    }

    private static String repeatDots(int length) {
        if (length <= 0) return "—";
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < Math.min(length, 14); index++) value.append('•');
        return value.toString();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout card;

        Holder(LinearLayout card) {
            super(card);
            this.card = card;
        }
    }
}
