package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** Native custom-field rows for card previews, details, and the editor. */
public final class FieldAdapter extends RecyclerView.Adapter<FieldAdapter.Holder> {
    public static final int PREVIEW = 0;
    public static final int DETAIL = 1;
    public static final int EDIT = 2;

    public interface Listener {
        void copy(String value, String label);
        void changed();
    }

    private final List<VaultEntry.Field> fields;
    private final int mode;
    private final boolean dark;
    private final Listener listener;

    public FieldAdapter(List<VaultEntry.Field> fields, boolean editing, boolean dark, Listener listener) {
        this(fields, editing ? EDIT : PREVIEW, dark, listener);
    }

    public FieldAdapter(List<VaultEntry.Field> fields, int mode, boolean dark, Listener listener) {
        this.fields = fields;
        this.mode = mode;
        this.dark = dark;
        this.listener = listener;
    }

    public List<VaultEntry.Field> getFields() {
        return fields;
    }

    public void moveItem(int from, int to) {
        if (from < 0 || from >= fields.size() || to < 0 || to >= fields.size() || from == to) return;
        VaultEntry.Field moved = fields.remove(from);
        fields.add(to, moved);
    }

    public void addField() {
        fields.add(new VaultEntry.Field("Field", ""));
        notifyItemInserted(fields.size() - 1);
        listener.changed();
    }

    public void removeField(int position) {
        if (position < 0 || position >= fields.size()) return;
        fields.remove(position);
        notifyItemRemoved(position);
        listener.changed();
    }

    private void moveFromHolder(Holder holder, int direction) {
        int position = holder.getBindingAdapterPosition();
        int target = position + direction;
        if (position == RecyclerView.NO_POSITION || target < 0 || target >= fields.size()) return;
        moveItem(position, target);
        notifyItemMoved(position, target);
        listener.changed();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context context = parent.getContext();
        LinearLayout row = NativeUi.column(context);
        row.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        RecyclerView.LayoutParams params = (RecyclerView.LayoutParams) row.getLayoutParams();
        if (mode == EDIT) {
            params.setMargins(0, 0, 0, NativeUi.dp(context, 8));
        } else if (mode == DETAIL) {
            NativeUi.padding(context, row, 0, 10);
        } else {
            NativeUi.padding(context, row, 0, 7);
        }
        return new Holder(row);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        VaultEntry.Field field = fields.get(position);
        Context context = holder.row.getContext();
        holder.row.removeAllViews();

        if (mode == PREVIEW) {
            bindPreview(holder.row, context, field);
        } else if (mode == DETAIL) {
            bindDetail(holder, context, field);
        } else {
            bindEditor(holder, context, field);
        }
    }

    private void bindPreview(LinearLayout row, Context context, VaultEntry.Field field) {
        LinearLayout line = NativeUi.row(context);
        TextView label = NativeUi.pill(context, field.label, dark);
        label.setTextSize(10);
        line.addView(label, new LinearLayout.LayoutParams(NativeUi.dp(context, 86),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(new View(context), new LinearLayout.LayoutParams(NativeUi.dp(context, 12), 1));
        TextView value = NativeUi.text(context, field.value.length() == 0 ? "—" : field.value, 15,
                field.value.length() == 0 ? NativeUi.subtleText(context, dark)
                        : NativeUi.primaryText(context, dark));
        line.addView(value, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(line);
        row.addView(NativeUi.divider(context, dark), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    private void bindDetail(Holder holder, Context context, VaultEntry.Field field) {
        LinearLayout row = holder.row;
        LinearLayout line = NativeUi.row(context);
        TextView label = NativeUi.pill(context, field.label, dark);
        label.setTextSize(10);
        line.addView(label, new LinearLayout.LayoutParams(NativeUi.dp(context, 78),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(new View(context), new LinearLayout.LayoutParams(NativeUi.dp(context, 8), 1));

        TextView value = NativeUi.text(context, field.value.length() == 0 ? "—" : field.value, 14,
                field.value.length() == 0 ? NativeUi.subtleText(context, dark)
                        : NativeUi.primaryText(context, dark));
        value.setLineSpacing(0, 1.25f);
        line.addView(value, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Button copy = NativeUi.smallButton(context, "Copy", false, dark);
        copy.setTextSize(10);
        copy.setTextColor(NativeUi.mutedText(context, dark));
        copy.setMinHeight(NativeUi.dp(context, 30));
        copy.setPadding(NativeUi.dp(context, 4), NativeUi.dp(context, 4),
                NativeUi.dp(context, 4), NativeUi.dp(context, 4));
        NativeUi.setIcon(copy, R.drawable.ic_copy, NativeUi.mutedText(context, dark), 13);
        copy.setCompoundDrawablePadding(NativeUi.dp(context, 3));
        copy.setOnClickListener(view -> listener.copy(field.value, field.label));
        line.addView(copy);

        ImageButton up = NativeUi.iconButton(context, R.drawable.ic_arrow_up,
                NativeUi.blue(context, dark), "Move field up", 28, true, dark);
        up.setEnabled(holder.getBindingAdapterPosition() > 0);
        up.setOnClickListener(view -> moveFromHolder(holder, -1));
        line.addView(up);
        ImageButton down = NativeUi.iconButton(context, R.drawable.ic_arrow_down,
                NativeUi.blue(context, dark), "Move field down", 28, true, dark);
        down.setEnabled(holder.getBindingAdapterPosition() < fields.size() - 1);
        down.setOnClickListener(view -> moveFromHolder(holder, 1));
        line.addView(down);
        row.addView(line);
        if (holder.getBindingAdapterPosition() < fields.size() - 1) {
            row.addView(NativeUi.divider(context, dark), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
    }

    private void bindEditor(Holder holder, Context context, VaultEntry.Field field) {
        EditText label = NativeUi.input(context, "Label", dark, false);
        label.setTextSize(13);
        label.setText(field.label);
        label.setPadding(NativeUi.dp(context, 10), NativeUi.dp(context, 9),
                NativeUi.dp(context, 10), NativeUi.dp(context, 9));
        label.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.label = text.toString().trim().length() == 0 ? "Field" : text.toString();
                listener.changed();
            }
            @Override public void afterTextChanged(Editable text) {}
        });

        EditText value = NativeUi.input(context, "Value", dark, false);
        value.setTextSize(13);
        value.setText(field.value);
        value.setPadding(NativeUi.dp(context, 10), NativeUi.dp(context, 9),
                NativeUi.dp(context, 10), NativeUi.dp(context, 9));
        value.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.value = text.toString();
                listener.changed();
            }
            @Override public void afterTextChanged(Editable text) {}
        });

        ImageButton up = NativeUi.iconButton(context, R.drawable.ic_arrow_up,
                NativeUi.mutedText(context, dark), "Move field up", 30);
        up.setEnabled(holder.getBindingAdapterPosition() > 0);
        up.setOnClickListener(view -> moveFromHolder(holder, -1));
        ImageButton down = NativeUi.iconButton(context, R.drawable.ic_arrow_down,
                NativeUi.mutedText(context, dark), "Move field down", 30);
        down.setEnabled(holder.getBindingAdapterPosition() < fields.size() - 1);
        down.setOnClickListener(view -> moveFromHolder(holder, 1));
        ImageButton remove = NativeUi.iconButton(context, R.drawable.ic_close,
                Color.parseColor(dark ? "#F87171" : "#94A3B8"), "Remove field", 30);
        remove.setOnClickListener(view -> removeField(holder.getBindingAdapterPosition()));

        boolean stacked = context.getResources().getDisplayMetrics().widthPixels
                < NativeUi.dp(context, 330);
        if (stacked) {
            LinearLayout top = NativeUi.row(context);
            top.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            top.addView(up);
            top.addView(down);
            top.addView(remove);
            holder.row.addView(top);
            holder.row.addView(value, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            LinearLayout line = NativeUi.row(context);
            line.addView(label, new LinearLayout.LayoutParams(NativeUi.dp(context, 100),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            line.addView(value, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            line.addView(up);
            line.addView(down);
            line.addView(remove);
            holder.row.addView(line);
        }
    }

    @Override
    public int getItemCount() {
        return fields.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout row;

        Holder(LinearLayout row) {
            super(row);
            this.row = row;
        }
    }
}
