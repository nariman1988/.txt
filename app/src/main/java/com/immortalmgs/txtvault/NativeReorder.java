package com.immortalmgs.txtvault;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

/** Native long-press dragging with Android's full-size drag shadow. */
final class NativeReorder {
    interface Listener {
        void onMove(int from, int to);
        void onDrop();
    }

    private NativeReorder() {}

    static ItemTouchHelper attach(RecyclerView recyclerView, RecyclerView.Adapter<?> adapter, Listener listener) {
        return attach(recyclerView, adapter, listener, true);
    }

    /**
     * Attach vertical drag reordering. When longPressDragEnabled is false, the
     * owner starts the helper from a dedicated grip's long-click callback.
     */
    static ItemTouchHelper attach(RecyclerView recyclerView, RecyclerView.Adapter<?> adapter,
                                  Listener listener, boolean longPressDragEnabled) {
        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder,
                                  RecyclerView.ViewHolder target) {
                int from = viewHolder.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                listener.onMove(from, to);
                adapter.notifyItemMoved(from, to);
                return true;
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder viewHolder, int direction) {
                // Reordering only; swiping is intentionally disabled.
            }

            @Override
            public void clearView(RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                listener.onDrop();
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return longPressDragEnabled;
            }

            @Override
            public boolean isItemViewSwipeEnabled() {
                return false;
            }
        });
        helper.attachToRecyclerView(recyclerView);
        return helper;
    }
}
