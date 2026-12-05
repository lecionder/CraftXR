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

import dev.craftxr.minecraft.InstallState;
import dev.craftxr.minecraft.SupportedVersions;

/** Selectable list of CraftXR-supported Minecraft versions. */
final class VersionAdapter extends RecyclerView.Adapter<VersionAdapter.Holder> {

    interface OnSelect { void onSelect(SupportedVersions.Supported version); }

    static final class Row {
        final SupportedVersions.Supported version;
        final InstallState install;
        final String releaseDate; // may be null when the manifest is unavailable

        Row(SupportedVersions.Supported version, InstallState install, String releaseDate) {
            this.version = version;
            this.install = install;
            this.releaseDate = releaseDate;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final OnSelect onSelect;
    private String selectedId;

    VersionAdapter(OnSelect onSelect) {
        this.onSelect = onSelect;
    }

    void submit(List<Row> newRows, String selected) {
        rows.clear();
        rows.addAll(newRows);
        selectedId = selected;
        notifyDataSetChanged();
    }

    void select(String id) {
        selectedId = id;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_version, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Row r = rows.get(position);
        h.id.setText("Minecraft " + r.version.id);
        h.note.setText(r.version.note);
        h.badge.setVisibility(r.version.recommended ? View.VISIBLE : View.GONE);
        String status;
        int dotColor;
        switch (r.install.status) {
            case INSTALLED: status = "Installed"; dotColor = R.color.cx_ok; break;
            case PARTIAL: status = "Incomplete"; dotColor = R.color.cx_warn; break;
            default: status = "Not installed"; dotColor = R.color.cx_text_faint; break;
        }
        String meta = status + "\nJava " + r.version.requiredJava();
        if (r.releaseDate != null && r.releaseDate.length() >= 10) meta += " · " + r.releaseDate.substring(0, 10);
        h.meta.setText(meta);
        h.dot.getBackground().mutate().setTint(ContextCompat.getColor(h.itemView.getContext(), dotColor));
        boolean selected = r.version.id.equals(selectedId);
        h.itemView.setSelected(selected);
        h.itemView.setOnClickListener(v -> {
            select(r.version.id);
            onSelect.onSelect(r.version);
        });
    }

    @Override
    public int getItemCount() { return rows.size(); }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView id, note, badge, meta;
        final View dot;

        Holder(View v) {
            super(v);
            id = v.findViewById(R.id.versionId);
            note = v.findViewById(R.id.versionNote);
            badge = v.findViewById(R.id.badge);
            meta = v.findViewById(R.id.versionMeta);
            dot = v.findViewById(R.id.stateDot);
        }
    }
}
