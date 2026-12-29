package com.immortalmgs.txtvault;

import android.content.Context;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** Native custom-field rows for cards, details, and the add/edit form. */
public final class FieldAdapter extends RecyclerView.Adapter<FieldAdapter.Holder> {
    public interface Listener {
        void copy(String value, String label);
        void changed();
    }

    private final List<VaultEntry.Field> fields;
    private final boolean editing;
    private final boolean dark;
    private final Listener listener;

    public FieldAdapter(List<VaultEntry.Field> fields, boolean editing, boolean dark, Listener listener) {
        this.fields = fields;
        this.editing = editing;
        this.dark = dark;
        this.listener = listener;
    }

    public List<VaultEntry.Field> getFields() {
        return fields;
    }

    public void moveItem(int from, int to) {
        VaultEntry.Field moved = fields.remove(from);
        fields.add(to, moved);
    }

    public void addField() {
        fields.add(new VaultEntry.Field("Field", ""));
        notifyItemInserted(fields.size() - 1);
    }

    public void removeField(int position) {
        if (position < 0 || position >= fields.size()) return;
        fields.remove(position);
        notifyItemRemoved(position);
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
        if (editing) {
            params.setMargins(0, 0, 0, NativeUi.dp(context, 8));
            NativeUi.padding(context, row, 12, 10);
            row.setBackground(NativeUi.box(context, 12, NativeUi.blueSurface(context, dark),
                    NativeUi.blueBorder(context, dark), 1));
        } else {
            NativeUi.padding(context, row, 0, 7);
            row.setBackgroundColor(Color.TRANSPARENT);
        }
        return new Holder(row);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        VaultEntry.Field field = fields.get(position);
        Context context = holder.row.getContext();
        holder.row.removeAllViews();

        if (!editing) {
            LinearLayout head = NativeUi.row(context);
            TextView label = NativeUi.pill(context, field.label, dark);
            head.addView(label);
            head.addView(new View(context), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button copy = NativeUi.smallButton(context, "Copy", false, dark);
            NativeUi.setIcon(copy, R.drawable.ic_copy, NativeUi.blue(context, dark), 16);
            copy.setOnClickListener(view -> listener.copy(field.value, field.label));
            head.addView(copy);
            holder.row.addView(head);
            TextView value = NativeUi.text(context, field.value, 15, NativeUi.primaryText(context, dark));
            holder.row.addView(value);
            View divider = NativeUi.divider(context, dark);
            holder.row.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1));
            return;
        }

        LinearLayout head = NativeUi.row(context);
        TextView grip = NativeUi.text(context, "↕ Hold", 12, NativeUi.subtleText(context, dark));
        head.addView(grip, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button remove = NativeUi.smallButton(context, "Remove", false, dark);
        int removeColor = Color.parseColor(dark ? "#F87171" : "#DC2626");
        remove.setTextColor(removeColor);
        NativeUi.setIcon(remove, R.drawable.ic_delete, removeColor, 16);
        remove.setOnClickListener(view -> removeField(holder.getBindingAdapterPosition()));
        head.addView(remove);
        holder.row.addView(head);

        EditText label = NativeUi.input(context, "Label", dark, false);
        label.setTextSize(14);
        label.setText(field.label);
        label.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.label = text.toString().trim().length() == 0 ? "Field" : text.toString();
                listener.changed();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        EditText value = NativeUi.input(context, "Value", dark, false);
        value.setTextSize(14);
        value.setText(field.value);
        value.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.value = text.toString();
                listener.changed();
            }
            @Override public void afterTextChanged(Editable text) {}
        });

        boolean wide = context.getResources().getDisplayMetrics().widthPixels >= NativeUi.dp(context, 600);
        if (wide) {
            LinearLayout inputs = NativeUi.row(context);
            inputs.addView(label, new LinearLayout.LayoutParams(NativeUi.dp(context, 120),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            inputs.addView(value, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            holder.row.addView(inputs);
        } else {
            holder.row.addView(label);
            holder.row.addView(NativeUi.space(context, 8));
            holder.row.addView(value);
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
