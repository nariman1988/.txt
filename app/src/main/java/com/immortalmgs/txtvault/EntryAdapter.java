package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Native password cards using the original white-and-blue visual language. */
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
        params.setMargins(NativeUi.dp(context, 2), 0, NativeUi.dp(context, 2), NativeUi.dp(context, 18));
        NativeUi.padding(context, card, 22, 22);
        card.setBackground(NativeUi.box(context, 22, NativeUi.cardBackground(context, dark),
                NativeUi.blueBorder(context, dark), 2));
        card.setElevation(NativeUi.dp(context, 2));
        return new Holder(card);
    }

    @Override
    public void onViewRecycled(@NonNull Holder holder) {
        holder.card.setTag(null);
        holder.card.animate().cancel();
        holder.card.setAlpha(1f);
        holder.card.setTranslationY(0f);
        super.onViewRecycled(holder);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        VaultEntry entry = items.get(position);
        Context context = holder.card.getContext();
        holder.card.removeAllViews();

        LinearLayout head = NativeUi.row(context);
        TextView grip = NativeUi.text(context, "↕", 18, NativeUi.subtleText(context, dark));
        grip.setGravity(android.view.Gravity.CENTER);
        grip.setLongClickable(true);
        grip.setOnLongClickListener(view -> {
            listener.drag(holder);
            return true;
        });
        head.addView(grip, new LinearLayout.LayoutParams(NativeUi.dp(context, 32), NativeUi.dp(context, 44)));

        String initial = entry.site == null || entry.site.trim().length() == 0
                ? "?" : entry.site.trim().substring(0, 1).toUpperCase(Locale.US);
        TextView avatar = NativeUi.avatar(context, initial, dark, 46);
        avatar.setOnClickListener(view -> listener.open(entry));
        head.addView(avatar, new LinearLayout.LayoutParams(NativeUi.dp(context, 46), NativeUi.dp(context, 46)));

        LinearLayout titleGroup = NativeUi.column(context);
        TextView site = NativeUi.text(context, entry.site, 18, NativeUi.primaryText(context, dark));
        site.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        site.setMaxLines(1);
        site.setEllipsize(TextUtils.TruncateAt.END);
        titleGroup.addView(site);
        if (entry.url.length() > 0) {
            TextView url = NativeUi.text(context, entry.url, 13, NativeUi.mutedText(context, dark));
            url.setMaxLines(1);
            url.setEllipsize(TextUtils.TruncateAt.END);
            titleGroup.addView(url);
        }
        head.addView(titleGroup, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        boolean compact = context.getResources().getDisplayMetrics().widthPixels < NativeUi.dp(context, 600);
        LinearLayout actions = NativeUi.row(context);
        actions.setGravity(compact ? android.view.Gravity.END : android.view.Gravity.START);
        Button edit = NativeUi.smallButton(context, "Edit", false, dark);
        NativeUi.setIcon(edit, R.drawable.ic_edit, NativeUi.blue(context, dark), 16);
        edit.setOnClickListener(view -> listener.edit(entry));
        actions.addView(edit);
        Button delete = NativeUi.smallButton(context, "Delete", false, dark);
        int deleteColor = Color.parseColor(dark ? "#F87171" : "#DC2626");
        delete.setTextColor(deleteColor);
        NativeUi.setIcon(delete, R.drawable.ic_delete, deleteColor, 16);
        delete.setOnClickListener(view -> listener.delete(entry));
        actions.addView(delete);
        if (!compact) head.addView(actions);
        holder.card.addView(head);
        if (compact) {
            LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionParams.setMargins(0, NativeUi.dp(context, 10), 0, 0);
            actions.setGravity(android.view.Gravity.END);
            holder.card.addView(actions, actionParams);
        }
        holder.card.addView(NativeUi.space(context, 16));

        boolean wide = context.getResources().getDisplayMetrics().widthPixels >= NativeUi.dp(context, 820);
        LinearLayout body = wide ? NativeUi.row(context) : NativeUi.column(context);
        LinearLayout details = NativeUi.column(context);
        LinearLayout detailsHead = NativeUi.row(context);
        TextView detailsTitle = NativeUi.sectionLabel(context, "Labels & details", dark);
        detailsTitle.setTextColor(NativeUi.blue(context, dark));
        detailsHead.addView(detailsTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView openDetails = NativeUi.text(context, "Open tab →", 11,
                NativeUi.subtleText(context, dark));
        openDetails.setOnClickListener(view -> listener.open(entry));
        detailsHead.addView(openDetails);
        details.addView(detailsHead);

        if (entry.fields.isEmpty()) {
            details.addView(NativeUi.text(context, "No additional fields", 14,
                    NativeUi.subtleText(context, dark)));
        } else {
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
            details.addView(fieldList, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout passwordBox = NativeUi.column(context);
        NativeUi.padding(context, passwordBox, 16, 16);
        passwordBox.setBackground(NativeUi.box(context, 16, NativeUi.blueSurface(context, dark),
                NativeUi.blueBorder(context, dark), 1));
        TextView passwordLabel = NativeUi.sectionLabel(context, "Password", dark);
        passwordBox.addView(passwordLabel);
        boolean visible = visiblePasswords.contains(entry.id);
        String displayed = visible ? entry.password : repeatDots(entry.password.length());
        TextView password = NativeUi.text(context, displayed, 16, NativeUi.primaryText(context, dark));
        password.setTypeface(android.graphics.Typeface.MONOSPACE);
        password.setMaxLines(2);
        password.setEllipsize(TextUtils.TruncateAt.END);
        passwordBox.addView(password);
        LinearLayout passwordActions = NativeUi.row(context);
        passwordActions.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button show = NativeUi.smallButton(context, visible ? "Hide" : "Show", false, dark);
        show.setMinimumWidth(0);
        NativeUi.setIcon(show, R.drawable.ic_eye, NativeUi.blue(context, dark), 16);
        show.setOnClickListener(view -> listener.togglePassword(entry));
        passwordActions.addView(show);
        Button copy = NativeUi.smallButton(context, "Copy", true, dark);
        NativeUi.setIcon(copy, R.drawable.ic_copy, Color.WHITE, 16);
        copy.setOnClickListener(view -> listener.copy(entry.password, entry.site + " password"));
        passwordActions.addView(copy);
        passwordBox.addView(passwordActions);

        if (wide) {
            body.addView(details, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            body.addView(passwordBox, new LinearLayout.LayoutParams(NativeUi.dp(context, 300),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            body.addView(details);
            body.addView(NativeUi.space(context, 14));
            body.addView(passwordBox);
        }
        holder.card.addView(body);

        View divider = NativeUi.divider(context, dark);
        holder.card.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout foot = NativeUi.row(context);
        foot.setPadding(0, NativeUi.dp(context, 12), 0, 0);
        LinearLayout meta = NativeUi.row(context);
        TextView dot = NativeUi.text(context, "●", 12, strengthColor(context, entry.password, dark));
        meta.addView(dot);
        String date = new SimpleDateFormat("d MMM yyyy", Locale.US).format(new Date(entry.updated));
        TextView metaText = NativeUi.text(context, strengthLabel(entry.password)
                + " password • Updated " + date, 12, NativeUi.mutedText(context, dark));
        meta.addView(metaText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        foot.addView(meta, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (entry.accountLabel.length() > 0) {
            TextView account = NativeUi.pill(context, entry.accountLabel, dark);
            foot.addView(account);
        }
        holder.card.addView(foot);
        holder.card.setOnClickListener(view -> listener.open(entry));

        if (holder.card.getTag() == null) {
            holder.card.setTag(Boolean.TRUE);
            NativeUi.animateIn(holder.card, Math.min(position * 60L, 240L));
        }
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

    private static int strengthScore(String value) {
        int score = 0;
        if (value.length() >= 8) score++;
        if (value.length() >= 12) score++;
        if (value.matches(".*[A-Z].*") && value.matches(".*[a-z].*")) score++;
        if (value.matches(".*[0-9].*")) score++;
        if (value.matches(".*[^A-Za-z0-9].*")) score++;
        return score;
    }

    private static String strengthLabel(String value) {
        int score = strengthScore(value);
        if (score <= 1) return "Weak";
        if (score == 2) return "Fair";
        if (score == 3) return "Good";
        return "Strong";
    }

    private static int strengthColor(Context context, String value, boolean dark) {
        int score = strengthScore(value);
        if (score <= 1) return Color.parseColor(dark ? "#F87171" : "#DC2626");
        if (score == 2) return Color.parseColor(dark ? "#FBBF24" : "#F59E0B");
        if (score == 3) return Color.parseColor(dark ? "#60A5FA" : "#3B82F6");
        return NativeUi.blue(context, dark);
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
