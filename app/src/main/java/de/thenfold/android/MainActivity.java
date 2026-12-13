package de.thenfold.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import de.thenfold.core.Journal;
import de.thenfold.core.MemoryRecapSchedule.Frequency;
import de.thenfold.core.Revision;

import java.time.LocalDate;
import java.util.Calendar;
import java.util.Locale;
import java.util.UUID;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

@SuppressWarnings("deprecation")
public final class MainActivity extends Activity {
    private static final int PICK_PHOTO = 1;
    private static final int EXPORT_HISTORY = 2;
    private static final int IMPORT_HISTORY = 3;
    private static final int RECAP_NOTIFICATIONS = 4;
    private static final int REPAIR_HISTORY = 5;
    private static final String REPAIR_SOURCE = "repair_source";
    private static final String REPAIR_FINGERPRINT = "repair_fingerprint";
    private static final String JOURNAL_STATE = "journal_state";
    private static final String PICKER_REQUEST = "picker_request";
    private static final String PICKER_URI = "picker_uri";
    private static final String RECAP_REQUEST = "recap_request";
    private static final Object LOADING = new Object();
    private static final Object LOAD_FAILED = new Object();

    private final Runnable observer = this::render;
    private AppLanguage language;
    private JournalUi ui;
    private AppAccess access;
    private MemoryRecapController recaps;
    private JournalSession session;
    private Bundle savedJournalState;
    private int pendingPickerRequest;
    private Uri pendingPickerUri;
    private HistoryTransfer.Repair pendingRepair;
    private UUID pendingRecapRequest;
    private LinearLayout shell;
    private FrameLayout body;
    private LinearLayout toolbar;
    private LinearLayout dateBar;
    private LinearLayout recapSlot;
    private ProgressBar progress;
    private EntryEditor editor;
    private RevisitPage revisitPage;
    private SettingsPage settingsPage;
    private SharePage sharePage;
    private MemoryRecapCard recapCard;
    private MemoryRecapController.Recap renderedRecap;
    private Button primaryAction;
    private ImageButton settingsAction;
    private Button asOfAction;
    private Button nowAction;
    private Object renderedContent;
    private JournalSession.Page renderedPage;
    private AppAccess.State renderedGate;
    private boolean secureWindow;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        language = AppLanguage.load(base);
        LocaleList deviceLocales = base.getResources().getConfiguration().getLocales();
        Locale locale = language.resolve(deviceLocales);
        if (!locale.equals(deviceLocales.get(0))) {
            Configuration override = new Configuration();
            override.setLocale(locale);
            applyOverrideConfiguration(override);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new JournalUi(this);
        access = new AppAccess(this, observer);
        recaps = MemoryRecapController.get(this);
        createShell();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }

        session = (JournalSession) getLastNonConfigurationInstance();
        if (state != null) {
            savedJournalState = state.getBundle(JOURNAL_STATE);
            if (savedJournalState == null) {
                savedJournalState = state;
            }
            pendingPickerRequest = state.getInt(PICKER_REQUEST);
            pendingPickerUri = state.getParcelable(PICKER_URI);
            String fingerprint = state.getString(REPAIR_FINGERPRINT);
            if (fingerprint != null) {
                pendingRepair = new HistoryTransfer.Repair(state.getParcelable(REPAIR_SOURCE), fingerprint);
            }
            String recap = state.getString(RECAP_REQUEST);
            pendingRecapRequest = recap == null ? null : UUID.fromString(recap);
        } else {
            pendingRecapRequest = MemoryRecapNotifications.openId(getIntent());
        }
        if (session == null) {
            render();
        } else {
            savedJournalState = null;
            session.observe(observer);
        }
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return session;
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (session != null) {
            Bundle journalState = new Bundle();
            session.saveState(journalState);
            state.putBundle(JOURNAL_STATE, journalState);
        } else if (savedJournalState != null) {
            state.putBundle(JOURNAL_STATE, savedJournalState);
        }
        if (pendingPickerUri != null) {
            state.putInt(PICKER_REQUEST, pendingPickerRequest);
            state.putParcelable(PICKER_URI, pendingPickerUri);
        }
        if (pendingRepair != null) {
            state.putParcelable(REPAIR_SOURCE, pendingRepair.source);
            state.putString(REPAIR_FINGERPRINT, pendingRepair.fingerprint);
        }
        if (pendingRecapRequest != null) {
            state.putString(RECAP_REQUEST, pendingRecapRequest.toString());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        UUID recap = MemoryRecapNotifications.openId(intent);
        if (recap != null) {
            pendingRecapRequest = recap;
            render();
        }
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            enterForeground();
        }
    }

    @Override
    public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
        super.onTopResumedActivityChanged(isTopResumedActivity);
        if (isTopResumedActivity) {
            enterForeground();
        } else {
            leaveForeground();
        }
    }

    @Override
    protected void onPause() {
        leaveForeground();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (session != null) {
            session.detach(observer);
        }
        leaveForeground();
        ui.dismissDialog();
        super.onDestroy();
    }

    private void enterForeground() {
        recaps.enterForeground(observer);
        access.enterForeground();
    }

    private void leaveForeground() {
        recaps.leaveForeground(observer);
        access.leaveForeground();
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (requestCode == REPAIR_HISTORY) {
                pendingRepair = null;
            }
            return;
        }
        if (requestCode == PICK_PHOTO || requestCode == EXPORT_HISTORY || requestCode == IMPORT_HISTORY
                || requestCode == REPAIR_HISTORY) {
            pendingPickerRequest = requestCode;
            pendingPickerUri = data.getData();
            deliverPickerResult();
        }
    }

    private void deliverPickerResult() {
        if (session == null || pendingPickerUri == null || access.state() != AppAccess.State.OPEN) {
            return;
        }
        int requestCode = pendingPickerRequest;
        Uri uri = pendingPickerUri;
        pendingPickerUri = null;
        switch (requestCode) {
            case PICK_PHOTO:
                session.selectPhoto(uri);
                break;
            case EXPORT_HISTORY:
                session.exportHistory(uri);
                break;
            case IMPORT_HISTORY:
                session.importHistory(uri);
                break;
            case REPAIR_HISTORY:
                if (pendingRepair != null) {
                    session.repairHistory(pendingRepair, uri);
                    pendingRepair = null;
                }
                break;
        }
    }

    private void createShell() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        } else {
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        shell = ui.column();
        shell.setBackgroundColor(ui.paper);
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int bottom = Math.max(edges.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
                view.setPadding(edges.left, edges.top, edges.right, bottom);
                return WindowInsets.CONSUMED;
            }
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        toolbar = ui.row();
        toolbar.setMinimumHeight(ui.dp(60));
        toolbar.setPadding(ui.dp(14), ui.dp(6), ui.dp(16), ui.dp(6));
        ui.add(shell, toolbar, 0);

        recapSlot = ui.column();
        recapSlot.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(8));
        recapSlot.setVisibility(View.GONE);
        ui.add(shell, recapSlot, 0);

        dateBar = ui.row();
        ui.add(shell, dateBar, 0);

        body = new FrameLayout(this);
        shell.addView(body, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ui.accent));
        progress.setVisibility(View.GONE);
        updateWindowPrivacy();
        setContentView(shell);
        shell.requestApplyInsets();
    }

    private void render() {
        if (isDestroyed()) {
            return;
        }
        AppAccess.State state = access.state();
        updateWindowPrivacy();
        if (state == AppAccess.State.INACTIVE) {
            ui.dismissDialog();
            if (!secureWindow) {
                shell.setVisibility(View.INVISIBLE);
                return;
            }
        }
        shell.setVisibility(View.VISIBLE);
        if (state != AppAccess.State.OPEN) {
            showGate(state);
            return;
        }
        if (session == null) {
            session = new JournalSession(this);
            session.load(savedJournalState);
            savedJournalState = null;
            session.observe(observer);
            return;
        }
        if (renderedGate != null) {
            hideKeyboard();
            renderedGate = null;
            toolbar.setVisibility(View.VISIBLE);
        }
        if (session.refreshShareForDisplayChange()) {
            return;
        }
        boolean zoneChanged = ui.updateZone(session.displayZone());
        Object content = switchContent();
        if (session.page != renderedPage || content != renderedContent || zoneChanged) {
            renderedPage = session.page;
            renderedContent = content;
            editor = null;
            revisitPage = null;
            settingsPage = null;
            sharePage = null;
            buildDateBar();
            body.removeAllViews();
            body.addView(buildPage(), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            body.addView(progress, new FrameLayout.LayoutParams(MATCH_PARENT, ui.dp(3), Gravity.TOP));
        }
        progress.setVisibility(session.busy ? View.VISIBLE : View.GONE);
        setActionEnabled(primaryAction, session.ready && !session.busy
                && (sharePage == null || session.sharePreview != null));
        setActionEnabled(settingsAction, !session.busy);
        setActionEnabled(asOfAction, !session.busy);
        setActionEnabled(nowAction, !session.busy);
        if (editor != null) {
            editor.refresh();
        }
        if (revisitPage != null) {
            revisitPage.setSaving(session.busy);
        }
        if (settingsPage != null) {
            settingsPage.refresh(session.busy, session.historyTransfer);
            settingsPage.setPasswordEnabled(secureWindow);
            if (session.chooseExportFile) {
                session.chooseExportFile = false;
                createHistoryFile("Thenfold-History.zip", EXPORT_HISTORY);
            }
        }
        if (sharePage != null) {
            sharePage.update(session.sharePreview, session.busy);
            launchShare();
        }
        if (session.message != 0) {
            Toast.makeText(this, session.message, Toast.LENGTH_LONG).show();
            session.message = 0;
        }
        renderRecap(zoneChanged);
        deliverPickerResult();
        deliverRecapRequest();
    }

    private void updateWindowPrivacy() {
        boolean secure = access.needsSecureWindow();
        if (secureWindow != secure) {
            secureWindow = secure;
            getWindow().setFlags(secure ? WindowManager.LayoutParams.FLAG_SECURE : 0,
                    WindowManager.LayoutParams.FLAG_SECURE);
            ui.setSecure(secure);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                shell.setImportantForContentCapture(secure ? View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
                        : View.IMPORTANT_FOR_CONTENT_CAPTURE_AUTO);
            }
        }
    }

    private void showGate(AppAccess.State state) {
        if (state == renderedGate) {
            return;
        }
        hideKeyboard();
        ui.dismissDialog();
        renderedGate = state;
        renderedPage = null;
        renderedContent = null;
        editor = null;
        revisitPage = null;
        settingsPage = null;
        sharePage = null;
        primaryAction = null;
        settingsAction = null;
        asOfAction = null;
        nowAction = null;
        recapSlot.setVisibility(View.GONE);
        toolbar.removeAllViews();
        toolbar.setVisibility(View.GONE);
        dateBar.removeAllViews();
        dateBar.setVisibility(View.GONE);
        body.removeAllViews();
        if (state == AppAccess.State.LOCKED) {
            body.addView(PasswordForm.lockScreen(ui, access), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        } else if (state != AppAccess.State.INACTIVE) {
            LinearLayout content = ui.contentColumn();
            content.setGravity(Gravity.CENTER_VERTICAL);
            ui.add(content, ui.heading(getString(R.string.password_protection), 29), 0);
            int message = state == AppAccess.State.UNAVAILABLE
                    ? R.string.password_error_read : R.string.password_checking;
            ui.add(content, ui.text(getString(message), 16, ui.muted), 8);
            if (state == AppAccess.State.UNAVAILABLE) {
                ui.add(content, ui.button(R.string.retry, true, access::checkPasswordFile), 12);
            }
            body.addView(ui.scroll(content), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
    }

    private static void setActionEnabled(View action, boolean enabled) {
        if (action != null) {
            action.setEnabled(enabled);
            action.setAlpha(enabled ? 1f : .52f);
        }
    }

    private Object switchContent() {
        switch (session.page) {
            case ENTRY:
                return session.history;
            case EDITOR:
                return session.draft;
            case HISTORY:
                return session.comparison;
            case REVISIT:
                return session.revisitDraft == null ? session.revisitSource : session.revisitDraft;
            case SHARE:
                return session.shareCard;
            case SETTINGS:
                return language;
            case CHRONICLE:
            default:
                return session.ready ? session.chronicle : session.busy ? LOADING : LOAD_FAILED;
        }
    }

    private View buildPage() {
        switch (session.page) {
            case ENTRY:
                header(R.string.entry, session.isAsOf() ? 0 : R.string.edit, session::openEditor);
                return entryPage();
            case EDITOR:
                header(session.draft.base == null ? R.string.new_entry : R.string.edit_entry,
                        R.string.save, () -> {
                            hideKeyboard();
                            session.save();
                        });
                editor = new EntryEditor(ui, session, this::choosePhoto);
                return editor;
            case HISTORY:
                header(R.string.history, R.string.share_action, session::openShare);
                return new HistoryPage(ui, session);
            case REVISIT:
                header(R.string.revisit_title, session.revisitDraft == null ? 0 : R.string.save, () -> {
                    hideKeyboard();
                    session.saveRevisit();
                });
                revisitPage = new RevisitPage(ui, session);
                return revisitPage;
            case SHARE:
                header(R.string.share_card, R.string.share_action, session::prepareShare);
                sharePage = new SharePage(ui, session);
                return sharePage;
            case SETTINGS:
                header(R.string.settings, 0, null);
                settingsPage = new SettingsPage(ui, access, language, selection -> {
                    selection.save(this);
                    recreate();
                }, recaps, this::changeRecapFrequency, () -> MemoryRecapNotifications.enable(this, RECAP_NOTIFICATIONS),
                        new HistoryBackupSettings(ui, session::checkExport, this::chooseHistoryImport,
                                this::chooseHistoryRepair, () -> session.importHistory(session.historyTransfer.savedCopy)),
                        this::openGitHubProject);
                return settingsPage;
            case CHRONICLE:
            default:
                if (session.isAsOf()) {
                    header(R.string.chronicle, 0, null);
                } else {
                    header(R.string.app_name, R.string.new_action, session::openEditor);
                    primaryAction.setContentDescription(getString(R.string.new_entry));
                }
                settingsAction = addToolbarIcon(R.drawable.ic_settings, R.string.settings, session::openSettings);
                return new TimelinePage(ui, session);
        }
    }

    private void renderRecap(boolean zoneChanged) {
        MemoryRecapController.Recap recap = session.ready ? recaps.pending() : null;
        if (recap != renderedRecap || zoneChanged) {
            renderedRecap = recap;
            recapSlot.removeAllViews();
            recapCard = recap == null ? null : new MemoryRecapCard(ui, recap, () -> openRecap(recap),
                    () -> recaps.dismiss(recap.id));
            if (recapCard != null) {
                ui.add(recapSlot, recapCard, 0);
            }
        }
        recapSlot.setVisibility(recapCard == null ? View.GONE : View.VISIBLE);
        if (recapCard != null) {
            recapCard.setBusy(session.busy);
        }
    }

    private void deliverRecapRequest() {
        if (pendingRecapRequest == null || !recaps.loaded() || !session.ready || session.busy) {
            return;
        }
        UUID id = pendingRecapRequest;
        pendingRecapRequest = null;
        MemoryRecapController.Recap recap = recaps.pending();
        if (recap != null && recap.id.equals(id)) {
            openRecap(recap);
        } else {
            Toast.makeText(this, R.string.error_memory_recap_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void openRecap(MemoryRecapController.Recap recap) {
        if (session.busy || access.state() != AppAccess.State.OPEN) {
            return;
        }
        Runnable open = () -> {
            hideKeyboard();
            session.writeRecapRevisit(recap.revision, () -> recaps.dismiss(recap.id));
        };
        if (hasUnsavedChanges()) {
            confirmDiscard(open);
        } else {
            open.run();
        }
    }

    private void changeRecapFrequency(Frequency frequency) {
        recaps.setFrequency(frequency);
        if (frequency != Frequency.OFF) {
            MemoryRecapNotifications.requestOnFirstEnable(this, RECAP_NOTIFICATIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == RECAP_NOTIFICATIONS) {
            render();
        }
    }

    private void buildDateBar() {
        dateBar.removeAllViews();
        asOfAction = null;
        nowAction = null;
        LocalDate date = session.asOfDate();
        boolean home = session.page == JournalSession.Page.CHRONICLE;
        if (!home && (date == null || session.page == JournalSession.Page.SETTINGS)) {
            dateBar.setVisibility(View.GONE);
            return;
        }

        dateBar.setVisibility(View.VISIBLE);
        dateBar.setPadding(ui.dp(20), ui.dp(date == null ? 8 : 0), ui.dp(20), ui.dp(8));
        if (date == null) {
            ui.addWeighted(dateBar, ui.heading(getString(R.string.chronicle), 34), 0);
            asOfAction = ui.button(R.string.as_of, false, this::chooseAsOfDate);
            ui.addCompact(dateBar, asOfAction, 8);
        } else {
            asOfAction = ui.button(getString(R.string.as_of_date, ui.shortDate(date)), false, this::chooseAsOfDate);
            asOfAction.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            ui.addWeighted(dateBar, asOfAction, 0);
            nowAction = ui.button(R.string.chronicle_now, true, () -> session.showChronicle(null));
            ui.addCompact(dateBar, nowAction, 8);
        }
    }

    private void chooseAsOfDate() {
        if (session.busy) {
            return;
        }
        LocalDate today = LocalDate.now();
        LocalDate date = session.asOfDate();
        LocalDate initial = date == null || date.isAfter(today) ? today : date;
        DatePickerDialog dialog = new DatePickerDialog(this,
                (picker, year, month, day) -> session.showChronicle(LocalDate.of(year, month + 1, day)),
                initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        DatePicker picker = dialog.getDatePicker();
        Configuration configuration = getResources().getConfiguration();
        // The picker header initializes with the process locale. Apply the app's selected locale.
        picker.dispatchConfigurationChanged(configuration);
        picker.setFirstDayOfWeek(Calendar.getInstance(configuration.getLocales().get(0)).getFirstDayOfWeek());
        picker.setMaxDate(System.currentTimeMillis());
        dialog.setButton(DialogInterface.BUTTON_POSITIVE, getText(R.string.show_as_of), dialog);
        ui.showDialog(dialog);
    }

    private void header(int title, int action, Runnable onAction) {
        toolbar.removeAllViews();
        primaryAction = null;
        settingsAction = null;
        boolean home = session.page == JournalSession.Page.CHRONICLE;
        if (home) {
            ImageView mark = new ImageView(this);
            mark.setImageResource(R.drawable.ic_thenfold);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            toolbar.addView(mark, new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34)));
        } else {
            addToolbarIcon(R.drawable.ic_back, R.string.back, this::goBack);
        }
        TextView heading = home ? ui.heading(getString(title), 23) : ui.text(getString(title), 20, ui.ink);
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setAccessibilityHeading(true);
        ui.addWeighted(toolbar, heading, home ? 9 : 5);
        if (action != 0) {
            primaryAction = ui.button(action, session.page != JournalSession.Page.ENTRY, onAction);
            ui.addCompact(toolbar, primaryAction, 8);
        }
    }

    private ImageButton addToolbarIcon(int icon, int label, Runnable onClick) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(icon);
        button.setBackground(ui.ripple(Color.TRANSPARENT, 12, 0x25773E49));
        button.setContentDescription(getString(label));
        button.setOnClickListener(view -> onClick.run());
        toolbar.addView(button, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        return button;
    }

    private View entryPage() {
        Revision first = session.history.get(0);
        Revision latest = session.latest();
        LinearLayout content = ui.contentColumn();
        ui.add(content, ui.heading(ui.date(first), 31), 0);
        ui.add(content, ui.text(ui.string(R.string.entry_date, ui.time(first)), 14, ui.muted), 3);
        if (latest.number() > 1) {
            ui.add(content, ui.text(ui.string(R.string.entry_edited, ui.shortDate(latest), ui.time(latest)), 14, ui.muted), 2);
        }

        LinearLayout versions = ui.row();
        ui.addWeighted(versions, ui.label(ui.versions(latest.number())), 0);
        ui.addCompact(versions, ui.button(R.string.history, false, session::openHistory), 8);
        ui.addCompact(versions, ui.button(R.string.share_action, false, session::openShare), 8);
        ui.add(content, versions, 10);
        if (latest.hasPhoto()) {
            ui.addPhoto(content, session.photoOf(latest), 245, 16);
        }
        if (Journal.hasText(latest.text())) {
            TextView text = ui.text(latest.text(), 18, ui.ink);
            text.setTextIsSelectable(true);
            text.setBackground(ui.card(ui.surface, 18));
            text.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            ui.add(content, text, 16);
        }
        return ui.scroll(content);
    }

    private void choosePhoto() {
        hideKeyboard();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent picker = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
            if (launchPicker(picker, PICK_PHOTO)) {
                return;
            }
        }
        Intent documents = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setType("image/*");
        if (!launchPicker(documents, PICK_PHOTO)) {
            Toast.makeText(this, R.string.error_picker, Toast.LENGTH_LONG).show();
        }
    }

    private void launchShare() {
        if (session.sharedImage == null) {
            return;
        }
        Uri image = session.sharedImage;
        session.sharedImage = null;
        try {
            startActivity(ShareCardProvider.chooser(this, image));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.error_share_target, Toast.LENGTH_LONG).show();
        }
    }

    private void chooseHistoryRepair() {
        HistoryTransfer result = session.historyTransfer;
        if (session.busy || result == null || result.repair == null) {
            return;
        }
        pendingRepair = result.repair;
        createHistoryFile("Thenfold-History-repaired.zip", REPAIR_HISTORY);
    }

    private void createHistoryFile(String name, int request) {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, name);
        chooseHistoryFile(create, request);
    }

    private void chooseHistoryImport() {
        Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        chooseHistoryFile(open, IMPORT_HISTORY);
    }

    private void chooseHistoryFile(Intent picker, int requestCode) {
        if (!session.busy && !launchPicker(picker, requestCode)) {
            Toast.makeText(this, R.string.error_document_picker, Toast.LENGTH_LONG).show();
        }
    }

    private boolean launchPicker(Intent picker, int requestCode) {
        try {
            startActivityForResult(picker, requestCode);
            return true;
        } catch (ActivityNotFoundException unavailable) {
            return false;
        }
    }

    private void openGitHubProject() {
        Intent project = new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.github_project_url)))
                .addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(project);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.error_github_link, Toast.LENGTH_LONG).show();
        }
    }

    private void goBack() {
        if (access.state() != AppAccess.State.OPEN || session == null) {
            finish();
            return;
        }
        if (session.busy) {
            return;
        }
        if (session.page == JournalSession.Page.CHRONICLE) {
            if (session.isAsOf()) {
                session.showChronicle(null);
            } else {
                finishAfterTransition();
            }
            return;
        }
        boolean editingEntry = session.page == JournalSession.Page.EDITOR;
        boolean editingRevisit = session.page == JournalSession.Page.REVISIT && session.revisitDraft != null;
        if (editingEntry || editingRevisit) {
            hideKeyboard();
            if (hasUnsavedChanges()) {
                confirmDiscard(session::back);
                return;
            }
        }
        session.back();
    }

    private boolean hasUnsavedChanges() {
        if (session.page == JournalSession.Page.EDITOR) {
            return session.draft.isDirty();
        }
        return session.page == JournalSession.Page.REVISIT && session.revisitDraft != null
                && !session.revisitDraft.text.isEmpty();
    }

    private void confirmDiscard(Runnable afterDiscard) {
        ui.showDialog(new AlertDialog.Builder(this)
                .setTitle(R.string.discard_title)
                .setMessage(R.string.discard_description)
                .setNegativeButton(R.string.continue_editing, null)
                .setPositiveButton(R.string.discard, (dialog, which) -> afterDiscard.run())
                .create());
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }
}
