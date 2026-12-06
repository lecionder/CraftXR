package dev.craftxr.launcher;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.InstallState;

/** Instance list on the launcher. Selection is single; the ⋯ button opens instance actions. */
final class InstanceAdapter extends RecyclerView.Adapter<InstanceAdapter.Holder> {

    interface Callbacks {
        void onSelect(Instance instance);
        void onMenu(Instance instance, View anchor);
    }

    static final class Row {
        final Instance instance;
        final InstallState install;
        /** Added content ("3 mods · 1 resource pack"), or empty. */
        final String content;

        Row(Instance instance, InstallState install, String content) {
            this.instance = instance;
            this.install = install;
            this.content = content == null ? "" : content;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final Callbacks callbacks;
    private int defaultMemoryMb;
    private String selectedId;

    InstanceAdapter(Callbacks callbacks) {
        this.callbacks = callbacks;
        setHasStableIds(true);
    }

    void submit(List<Row> newRows, String selected, int defaultMemoryMb) {
        rows.clear();
        rows.addAll(newRows);
        selectedId = selected;
        this.defaultMemoryMb = defaultMemoryMb;
        notifyDataSetChanged();
    }

    @Override
    public long getItemId(int position) {
        return rows.get(position).instance.id.hashCode();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_instance, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Row r = rows.get(position);
        Instance i = r.instance;
        h.name.setText(i.name);
        h.version.setText(i.minecraftVersion);
        String mem = i.memoryMbOverride != null ? i.memoryMbOverride + " MB (custom)" : defaultMemoryMb + " MB";
        h.meta.setText(r.install.describe() + " · " + (r.content.isEmpty() ? "Fabric + Vivecraft" : r.content) + " · " + mem);
        int dot;
        switch (r.install.status) {
            case INSTALLED: dot = R.color.cx_ok; break;
            case METADATA:
            case PARTIAL: dot = R.color.cx_warn; break;
            default: dot = R.color.cx_text_faint; break;
        }
        h.dot.getBackground().mutate().setTint(ContextCompat.getColor(h.itemView.getContext(), dot));
        h.itemView.setSelected(i.id.equals(selectedId));
        h.itemView.setContentDescription(i.name + ", Minecraft " + i.minecraftVersion + ", " + r.install.describe());
        h.itemView.setOnClickListener(v -> {
            selectedId = i.id;
            notifyDataSetChanged();
            callbacks.onSelect(i);
        });
        h.menu.setOnClickListener(v -> callbacks.onMenu(i, v));
    }

    @Override
    public int getItemCount() { return rows.size(); }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView name, version, meta;
        final View dot, menu;

        Holder(View v) {
            super(v);
            name = v.findViewById(R.id.instanceName);
            version = v.findViewById(R.id.versionBadge);
            meta = v.findViewById(R.id.instanceMeta);
            dot = v.findViewById(R.id.stateDot);
            menu = v.findViewById(R.id.instanceMenu);
        }
    }
}
