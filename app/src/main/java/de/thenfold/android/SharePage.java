package de.thenfold.android;

import android.app.AlertDialog;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;

import java.util.ArrayList;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class SharePage extends ScrollView {
    private final JournalUi ui;
    private final JournalSession session;
    private final ShareCard card;
    private final List<Revision> versions;
    private final List<Button> selectors = new ArrayList<>(2);
    private final Switch twoVersions;
    private final ImageView image;
    private final TextView shortened;
    private final Button retry;
    private ShareCardRenderer.Preview shown;

    SharePage(JournalUi ui, JournalSession session) {
        super(ui.context);
        this.ui = ui;
        this.session = session;
        card = session.shareCard;
        versions = card.versions();
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        boolean pair = versions.size() == 2;
        LinearLayout options = ui.column();
        ui.panel(options);
        twoVersions = new Switch(ui.context);
        twoVersions.setText(R.string.share_two_versions);
        twoVersions.setTextColor(ui.ink);
        twoVersions.setTextSize(16);
        twoVersions.setMinHeight(ui.dp(48));
        twoVersions.setSwitchPadding(ui.dp(12));
        twoVersions.setChecked(pair);
        twoVersions.setOnCheckedChangeListener((control, checked) -> setTwoVersions(checked));
        if (session.history.size() > 1) {
            ui.add(options, twoVersions, 0);
            ui.divider(options);
        }

        addSelector(options, pair ? R.string.older_version : R.string.choose_version, 0);
        if (pair) {
            addSelector(options, R.string.newer_version, 1);
        }
        ui.add(content, options, 0);
        if (versions.stream().anyMatch(version -> version.attachment() != null)) {
            ui.add(content, ui.text(ui.string(R.string.share_text_file_notice), 14, ui.muted), 12);
        }

        shortened = ui.text(ui.string(R.string.share_text_shortened), 14, ui.accent);
        shortened.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        shortened.setBackground(ui.shape(ui.accentLight, 14));
        ui.add(content, shortened, 16);
        image = new ImageView(ui.context);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription(ui.string(R.string.share_card_preview));
        image.setBackground(ui.shape(ui.paper, 14));
        image.setClipToOutline(true);
        ui.add(content, image, 16);
        retry = ui.button(R.string.retry, false, () -> session.selectShare(card));
        ui.add(content, retry, 16);
    }

    void update(ShareCardRenderer.Preview preview, boolean busy) {
        twoVersions.setEnabled(!busy);
        for (Button selector : selectors) {
            selector.setEnabled(!busy);
        }
        if (shown != preview) {
            shown = preview;
            image.setImageBitmap(preview == null ? null : preview.image);
        }
        image.setVisibility(preview == null ? GONE : VISIBLE);
        shortened.setVisibility(preview != null && preview.shortened ? VISIBLE : GONE);
        retry.setVisibility(!busy && preview == null ? VISIBLE : GONE);
    }

    private void addSelector(LinearLayout content, int label, int position) {
        Revision selected = versions.get(position);
        String version = ui.versionLabel(selected);
        boolean pair = versions.size() == 2;
        if (pair) {
            ui.add(content, ui.label(ui.string(label)), position == 0 ? 8 : 12);
        }
        int spacing = pair ? 4 : 8;
        List<Revision> choices = card.choices(session.history, position);
        if (choices.size() < 2) {
            ui.add(content, ui.text(version, 16, ui.ink), spacing);
            return;
        }
        Button button = ui.selector(version, () -> chooseVersion(label, position, choices));
        button.setContentDescription(pair ? ui.string(label) + ", " + version : version);
        ui.add(content, button, spacing);
        selectors.add(button);
    }

    private void chooseVersion(int label, int position, List<Revision> choices) {
        Revision current = versions.get(position);
        List<String> labels = new ArrayList<>(choices.size());
        for (Revision revision : choices) {
            labels.add(ui.versionLabel(revision));
        }
        ui.showDialog(new AlertDialog.Builder(ui.context)
                .setTitle(label)
                .setSingleChoiceItems(labels.toArray(new String[0]), choices.indexOf(current), (dialog, index) -> {
                    dialog.dismiss();
                    Revision selected = choices.get(index);
                    if (selected.number() != current.number()) {
                        session.selectShare(card.withVersion(position, selected));
                    }
                })
                .setNegativeButton(R.string.close, null)
                .create());
    }

    private void setTwoVersions(boolean checked) {
        if (checked) {
            Revision current = versions.get(0);
            int position = session.history.indexOf(current);
            Revision neighbor = session.history.get(position == 0 ? 1 : position - 1);
            session.selectShare(ShareCard.of(current, neighbor));
        } else {
            session.selectShare(ShareCard.of(card.primaryVersion(), null));
        }
    }
}
