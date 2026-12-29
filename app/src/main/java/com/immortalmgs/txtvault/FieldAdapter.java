package com.immortalmgs.txtvault;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** Native custom-field rows for details and the add/edit form. */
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
        params.setMargins(0, 0, 0, NativeUi.dp(context, 8));
        NativeUi.padding(context, row, 12, 10);
        row.setBackground(NativeUi.box(context, 12,
                NativeUi.color(context, dark, "#F8FAFC", "#0F172A"),
                NativeUi.color(context, dark, "#E2E8F0", "#334155"), 1));
        return new Holder(row);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        VaultEntry.Field field = fields.get(position);
        Context context = holder.row.getContext();
        holder.row.removeAllViews();
        int primary = NativeUi.color(context, dark, "#0F172A", "#E2E8F0");
        int blue = NativeUi.color(context, dark, "#2563EB", "#60A5FA");

        if (!editing) {
            LinearLayout head = NativeUi.row(context);
            TextView label = NativeUi.text(context, field.label, 12, blue);
            label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            head.addView(label, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            Button copy = NativeUi.button(context, "Copy", false, dark);
            copy.setOnClickListener(view -> listener.copy(field.value, field.label));
            head.addView(copy);
            holder.row.addView(head);
            // The value has its own full-width line instead of being squeezed
            // between the label and Copy button.
            holder.row.addView(NativeUi.text(context, field.value, 16, primary));
            return;
        }

        LinearLayout head = NativeUi.row(context);
        TextView grip = NativeUi.text(context, "↕ Hold", 12,
                NativeUi.color(context, dark, "#94A3B8", "#8291A7"));
        head.addView(grip);
        Button remove = NativeUi.button(context, "Remove", false, dark);
        remove.setOnClickListener(view -> removeField(holder.getBindingAdapterPosition()));
        head.addView(remove);
        holder.row.addView(head);

        EditText label = NativeUi.input(context, "Label", dark, false);
        label.setText(field.label);
        label.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.label = text.toString().trim().length() == 0 ? "Field" : text.toString();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        holder.row.addView(label);

        EditText value = NativeUi.input(context, "Value", dark, false);
        value.setText(field.value);
        value.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                field.value = text.toString();
                listener.changed();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        holder.row.addView(value);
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
