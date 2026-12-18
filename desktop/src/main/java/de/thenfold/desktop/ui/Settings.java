package de.thenfold.desktop.ui;

import de.thenfold.core.AppLock;
import de.thenfold.core.MemoryRecapSchedule;
import de.thenfold.core.MemoryRecapSchedule.Frequency;
import de.thenfold.core.MemoryRecapSchedule.Versions;
import de.thenfold.desktop.io.DesktopData;

import javax.swing.*;
import java.awt.*;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Random;

import static de.thenfold.desktop.ui.Ui.*;

final class Settings {
    private final DesktopData data;
    private final AppLock.Session access;
    private final Chronicle owner;
    private final JDialog dialog;
    private final JPanel passwordActions = panel(10);

    Settings(DesktopData data, AppLock.Session access, Chronicle owner) {
        this.data = data;
        this.access = access;
        this.owner = owner;
        dialog = dialog(owner, "settings");
    }

    void open() {
        JPanel sections = panel(24);
        JPanel backups = panel(8);
        backups.add(label(t("backup"), STRONG, INK), BorderLayout.NORTH);
        JButton load = button("import", () -> Backups.load(dialog, data.journal, () -> {
            dialog.dispose();
            owner.reload(null, null, 0);
        }));
        backups.add(row(button("export", () -> Backups.export(dialog, data.journal)), load,
                Box.createHorizontalGlue()));
        JTextField path = new JTextField(data.directory.toString(), 36);
        path.setEditable(false);
        path.setBorder(null);
        path.setBackground(SURFACE);
        path.setCaretPosition(0);
        path.setForeground(MUTED);
        path.getAccessibleContext().setAccessibleName(t("dataFolder"));
        backups.add(row(label(t("dataFolder"), BODY, MUTED), path), BorderLayout.SOUTH);
        sections.add(backups, BorderLayout.NORTH);
        passwordButtons();
        sections.add(passwordActions);
        JPanel recaps = panel(8);
        recaps.add(label(t("recaps"), STRONG, INK), BorderLayout.NORTH);
        recaps.add(label(t("recapDetails"), BODY, MUTED));
        recaps.add(button("recapSettings", this::recaps), BorderLayout.SOUTH);
        sections.add(recaps, BorderLayout.SOUTH);
        dialog.add(sections);
        dialog.add(row(Box.createHorizontalGlue(), button("close", dialog::dispose)), BorderLayout.SOUTH);
        showDialog(dialog);
    }

    private void passwordButtons() {
        boolean enabled = data.lock.isEnabled();
        passwordActions.removeAll();
        passwordActions.add(label(t("protection"), STRONG, INK), BorderLayout.NORTH);
        JButton change = button(enabled ? "changePassword" : "setPassword", () -> password(false));
        JButton disable = button("disable", () -> password(true));
        disable.setVisible(enabled);
        passwordActions.add(row(change, disable, Box.createHorizontalGlue()));
        passwordActions.add(label(t("accessOnly"), BODY, MUTED), BorderLayout.SOUTH);
        passwordActions.revalidate();
        passwordActions.repaint();
    }

    private void password(boolean disable) {
        boolean enabled = data.lock.isEnabled();
        String action = disable ? "disable" : enabled ? "changePassword" : "setPassword";
        JDialog form = dialog(dialog, action);
        JPanel fields = new JPanel(new GridLayout(0, 2, 14, 14));
        fields.setOpaque(false);
        JPasswordField old = field(fields, "current", enabled);
        JPasswordField next = field(fields, "newPassword", !disable);
        JPasswordField repeat = field(fields, "repeat", !disable);
        form.add(fields);
        if (!disable) {
            form.add(label(t("requirements", AppLock.MIN_PASSWORD_LENGTH, AppLock.MAX_PASSWORD_LENGTH),
                    BODY, MUTED), BorderLayout.NORTH);
        }
        JButton submit = button(action, null, true, () -> {
            char[] current = old.getPassword();
            char[] replacement = next.getPassword();
            char[] confirmation = repeat.getPassword();
            try {
                Work.run(form, () -> disable ? access.disablePassword(current)
                        : access.setPassword(current, replacement, confirmation), result -> {
                    if (result == AppLock.Result.SUCCESS) {
                        form.dispose();
                        passwordButtons();
                        dialog.pack();
                    } else {
                        message(form, t("password." + result));
                    }
                });
            } finally {
                Arrays.fill(current, '\0');
                Arrays.fill(replacement, '\0');
                Arrays.fill(confirmation, '\0');
            }
        });
        form.getRootPane().setDefaultButton(submit);
        form.add(row(Box.createHorizontalGlue(), button("cancel", form::dispose), submit), BorderLayout.SOUTH);
        showDialog(form);
        old.setText("");
        next.setText("");
        repeat.setText("");
    }

    private static JPasswordField field(JPanel fields, String key, boolean visible) {
        JPasswordField field = new JPasswordField(18);
        if (visible) {
            JLabel label = label(t(key), BODY, INK);
            label.setLabelFor(field);
            fields.add(label);
            fields.add(field);
        }
        return field;
    }

    private void recaps() {
        Work.run(dialog, () -> MemoryRecapSchedule.read(data.recaps), schedule -> {
            JDialog form = dialog(dialog, "recaps");
            JComboBox<String> frequency = choices(Frequency.values(), schedule.frequency());
            JComboBox<String> versions = choices(Versions.values(), schedule.versions());
            JPanel fields = new JPanel(new GridLayout(0, 2, 12, 12));
            fields.setOpaque(false);
            fields.add(label(t("frequency"), STRONG, INK));
            fields.add(frequency);
            fields.add(label(t("recapVersions"), STRONG, INK));
            fields.add(versions);
            form.add(fields);
            JButton save = button("save", null, true, () -> {
                MemoryRecapSchedule updated = schedule.withVersions(Versions.values()[versions.getSelectedIndex()])
                        .withFrequency(Frequency.values()[frequency.getSelectedIndex()],
                                Instant.now(), ZoneId.systemDefault(), new Random());
                Work.run(form, () -> {
                    updated.write(data.recaps);
                    return updated;
                }, saved -> form.dispose());
            });
            form.add(row(Box.createHorizontalGlue(), button("cancel", form::dispose), save), BorderLayout.SOUTH);
            showDialog(form);
        });
    }

    private static JComboBox<String> choices(Enum<?>[] values, Enum<?> selected) {
        JComboBox<String> combo = new JComboBox<>();
        for (Enum<?> value : values) {
            combo.addItem(t("recap." + value));
        }
        combo.setSelectedIndex(selected.ordinal());
        return combo;
    }
}
