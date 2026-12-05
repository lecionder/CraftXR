package dev.craftxr.launcher;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.IOException;

import dev.craftxr.minecraft.Instance;
import dev.craftxr.minecraft.InstanceStore;
import dev.craftxr.minecraft.SupportedVersions;

/** Create / rename / memory / delete dialogs. Validation errors stay inline; the dialog stays open. */
final class InstanceDialogs {
    interface Done { void onDone(Instance instance); }

    private InstanceDialogs() {}

    static void create(Activity a, InstanceStore store, int defaultMemoryMb, Done done) {
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_instance, null);
        TextInputLayout nameLayout = v.findViewById(R.id.nameLayout);
        TextInputEditText name = v.findViewById(R.id.nameInput);
        name.setText(suggestName(store));
        ChipGroup chips = v.findViewById(R.id.versionChips);
        for (SupportedVersions.Supported s : SupportedVersions.all()) {
            Chip c = new Chip(a);
            c.setId(View.generateViewId());
            c.setTag(s.id);
            c.setText(s.recommended ? s.id + " ★" : s.id);
            c.setCheckable(true);
            c.setChecked(s.recommended);
            chips.addView(c);
        }
        MemoryBinding mem = MemoryBinding.bind(v, null, defaultMemoryMb);

        AlertDialog d = new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.create_instance)
                .setView(v)
                .setPositiveButton(R.string.create, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            Chip checked = chips.findViewById(chips.getCheckedChipId());
            String version = checked == null ? SupportedVersions.recommended().id : (String) checked.getTag();
            try {
                Instance i = store.create(String.valueOf(name.getText()), version, mem.value());
                d.dismiss();
                done.onDone(i);
            } catch (IllegalArgumentException e) {
                nameLayout.setError(e.getMessage());
            } catch (IOException e) {
                d.dismiss();
                ErrorDialogs.show(a, e, null);
            }
        }));
        d.show();
    }

    static void rename(Activity a, InstanceStore store, Instance instance, Done done) {
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_instance, null);
        v.findViewById(R.id.versionSection).setVisibility(View.GONE);
        v.findViewById(R.id.memorySection).setVisibility(View.GONE);
        TextInputLayout nameLayout = v.findViewById(R.id.nameLayout);
        TextInputEditText name = v.findViewById(R.id.nameInput);
        name.setText(instance.name);
        name.selectAll();
        AlertDialog d = new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.rename_instance)
                .setView(v)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            try {
                store.rename(instance.id, String.valueOf(name.getText()));
                d.dismiss();
                done.onDone(instance);
            } catch (IllegalArgumentException e) {
                nameLayout.setError(e.getMessage());
            } catch (IOException e) {
                d.dismiss();
                ErrorDialogs.show(a, e, null);
            }
        }));
        d.show();
    }

    static void memory(Activity a, InstanceStore store, Instance instance, int defaultMemoryMb, Done done) {
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_instance, null);
        v.findViewById(R.id.nameLayout).setVisibility(View.GONE);
        v.findViewById(R.id.versionSection).setVisibility(View.GONE);
        MemoryBinding mem = MemoryBinding.bind(v, instance.memoryMbOverride, defaultMemoryMb);
        new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.instance_memory)
                .setView(v)
                .setPositiveButton(R.string.save, (dd, w) -> {
                    try {
                        store.setMemoryOverride(instance.id, mem.value());
                        done.onDone(instance);
                    } catch (IOException | IllegalArgumentException e) {
                        ErrorDialogs.show(a, e, null);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    static void delete(Activity a, InstanceStore store, Instance instance, Done done) {
        new MaterialAlertDialogBuilder(a)
                .setTitle(a.getString(R.string.delete_instance_title, instance.name))
                .setMessage(R.string.delete_instance_body)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    try {
                        store.delete(instance.id);
                        done.onDone(instance);
                    } catch (IOException e) {
                        ErrorDialogs.show(a, e, null);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static String suggestName(InstanceStore store) {
        for (int n = store.list().size() + 1; ; n++) {
            String candidate = "Instance " + n;
            try {
                store.validateName(candidate, null);
                return candidate;
            } catch (IllegalArgumentException ignored) {
                // taken; try next
            }
        }
    }

    /** "Custom memory" switch + slider; value() is null when the launcher default applies. */
    private static final class MemoryBinding {
        MaterialSwitch toggle;
        Slider slider;

        static MemoryBinding bind(View root, Integer current, int defaultMb) {
            MemoryBinding m = new MemoryBinding();
            m.toggle = root.findViewById(R.id.customMemorySwitch);
            m.slider = root.findViewById(R.id.memorySlider);
            TextView label = root.findViewById(R.id.memoryValue);
            int start = current != null ? current : defaultMb;
            m.slider.setValue(Math.max(1024, Math.min(4096, Math.round(start / 256f) * 256)));
            m.toggle.setChecked(current != null);
            Runnable refresh = () -> {
                boolean on = m.toggle.isChecked();
                m.slider.setEnabled(on);
                m.slider.setAlpha(on ? 1f : 0.4f);
                label.setText(on ? (int) m.slider.getValue() + " MB"
                        : root.getContext().getString(R.string.uses_default_memory, defaultMb));
            };
            m.toggle.setOnCheckedChangeListener((b, c) -> refresh.run());
            m.slider.addOnChangeListener((s, val, user) -> refresh.run());
            refresh.run();
            return m;
        }

        Integer value() {
            return toggle.isChecked() ? (int) slider.getValue() : null;
        }
    }
}
