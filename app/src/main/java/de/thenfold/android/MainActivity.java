package de.thenfold.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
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
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import de.thenfold.core.MemoryRecapSchedule.Frequency;
import de.thenfold.core.TextFile;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

@SuppressWarnings("deprecation")
public final class MainActivity extends Activity {
    private static final int PICK_PHOTO = 1;
    private static final int EXPORT_HISTORY = 2;
    private static final int IMPORT_HISTORY = 3;
    private static final int RECAP_NOTIFICATIONS = 4;
    private static final int REPAIR_HISTORY = 5;
    private static final int PICK_TEXT_FILE = 6;
    private static final int EXPORT_TEXT_FILE = 7;
    private static final int EXPORT_ENCRYPTED_HISTORY = 8;
    private static final int REPAIR_ENCRYPTED_HISTORY = 9;
    private static final String REPAIR_SOURCE = "repair_source";
    private static final String REPAIR_FINGERPRINT = "repair_fingerprint";
    private static final String REPAIR_ENCRYPTED = "repair_encrypted";
    private static final String JOURNAL_STATE = "journal_state";
    private static final String PICKER_REQUEST = "picker_request";
    private static final String PICKER_URI = "picker_uri";
    private static final String TEXT_FILE_COPY = "text_file_copy";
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
    private byte[] pendingTextFileCopy;
    private HistoryTransfer.Repair pendingRepair;
    private char[] pendingBackupPassword;
    private HistoryTransfer promptedImport;
    private UUID pendingRecapRequest;
    private LinearLayout shell;
    private FrameLayout body;
    private LinearLayout toolbar;
    private ChronicleBar dateBar;
    private ScrollView recapSlot;
    private ProgressBar progress;
    private EntryEditor editor;
    private ChronicleDiffPage diffPage;
    private RevisitPage revisitPage;
    private SettingsPage settingsPage;
    private SharePage sharePage;
    private MemoryRecapCard recapCard;
    private MemoryRecapController.Recap renderedRecap;
    private Button primaryAction;
    private ImageButton settingsAction;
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
            pendingTextFileCopy = state.getByteArray(TEXT_FILE_COPY);
            String fingerprint = state.getString(REPAIR_FINGERPRINT);
            if (fingerprint != null) {
                pendingRepair = new HistoryTransfer.Repair(state.getParcelable(REPAIR_SOURCE), fingerprint,
                        state.getBoolean(REPAIR_ENCRYPTED));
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
        if (pendingTextFileCopy != null) {
            state.putByteArray(TEXT_FILE_COPY, pendingTextFileCopy);
        }
        if (pendingRepair != null) {
            state.putParcelable(REPAIR_SOURCE, pendingRepair.source);
            state.putString(REPAIR_FINGERPRINT, pendingRepair.fingerprint);
            state.putBoolean(REPAIR_ENCRYPTED, pendingRepair.encrypted);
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
        clearHistoryDestination();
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
            if (isHistoryDestination(requestCode)) {
                clearHistoryDestination();
            } else if (requestCode == EXPORT_TEXT_FILE) {
                pendingTextFileCopy = null;
            }
            return;
        }
        if (requestCode == PICK_PHOTO || requestCode == PICK_TEXT_FILE || requestCode == EXPORT_TEXT_FILE
                || isHistoryDestination(requestCode) || requestCode == IMPORT_HISTORY) {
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
        if (requestCode == EXPORT_TEXT_FILE && session.busy) {
            // A recreated activity may still be loading when the destination arrives.
            return;
        }
        Uri uri = pendingPickerUri;
        pendingPickerUri = null;
        switch (requestCode) {
            case PICK_PHOTO:
                session.selectPhoto(uri);
                break;
            case PICK_TEXT_FILE:
                session.selectTextFile(uri);
                break;
            case EXPORT_TEXT_FILE:
                if (pendingTextFileCopy != null) {
                    byte[] copy = pendingTextFileCopy;
                    pendingTextFileCopy = null;
                    session.exportTextFile(uri, copy);
                }
                break;
            case EXPORT_HISTORY:
            case EXPORT_ENCRYPTED_HISTORY:
            case REPAIR_HISTORY:
            case REPAIR_ENCRYPTED_HISTORY:
                saveHistory(requestCode, uri);
                break;
            case IMPORT_HISTORY:
                session.importHistory(uri);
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
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if ((getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    != Configuration.UI_MODE_NIGHT_YES) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }

        shell = ui.column();
        shell.setBackgroundColor(ui.paper);
        int gutter = ui.dp(Math.max(0, (getResources().getConfiguration().screenWidthDp - 720) / 2));
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int bottom = Math.max(edges.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
                view.setPadding(edges.left + gutter, edges.top, edges.right + gutter, bottom);
                return WindowInsets.CONSUMED;
            }
            view.setPadding(insets.getSystemWindowInsetLeft() + gutter, insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight() + gutter, insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        toolbar = ui.row();
        toolbar.setMinimumHeight(ui.dp(64));
        ui.add(shell, toolbar, 0);

        recapSlot = new ScrollView(this) {
            @Override
            protected void onMeasure(int width, int height) {
                // Leave room for the open page even with the keyboard or large text.
                int limit = MeasureSpec.getSize(height) / 2;
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        recapSlot.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(8));
        recapSlot.setVisibility(View.GONE);
        ui.add(shell, recapSlot, 0);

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
            diffPage = null;
            revisitPage = null;
            settingsPage = null;
            sharePage = null;
            body.removeAllViews();
            View page = buildPage();
            if (session.isAsOf() && dateBar != null) {
                LinearLayout snapshot = ui.column();
                ui.add(snapshot, dateBar, 0);
                snapshot.addView(page, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
                page = snapshot;
            }
            body.addView(page, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            body.addView(progress, new FrameLayout.LayoutParams(MATCH_PARENT, ui.dp(3), Gravity.TOP));
        }
        progress.setVisibility(session.busy ? View.VISIBLE : View.GONE);
        ui.setActionEnabled(primaryAction, session.ready && !session.busy
                && (sharePage == null || session.sharePreview != null));
        ui.setActionEnabled(settingsAction, !session.busy);
        if (dateBar != null) {
            dateBar.refresh(session);
        }
        if (diffPage != null) {
            diffPage.setBusy(session.busy);
        }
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
                chooseHistoryFormat(null);
            }
            HistoryTransfer result = session.historyTransfer;
            if (result != promptedImport) {
                promptedImport = result;
                if (result != null && result.passwordSource != null) {
                    resumeHistoryImport();
                }
            }
        }
        if (sharePage != null) {
            sharePage.update(session.sharePreview, session.busy);
            launchShare();
        }
        if (session.textFilePreview != null) {
            hideKeyboard();
            TextFile preview = session.textFilePreview;
            session.textFilePreview = null;
            TextFilePreview.show(ui, preview, () -> createTextFile(preview));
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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
        diffPage = null;
        revisitPage = null;
        settingsPage = null;
        sharePage = null;
        primaryAction = null;
        settingsAction = null;
        recapSlot.setVisibility(View.GONE);
        toolbar.removeAllViews();
        toolbar.setVisibility(View.GONE);
        dateBar = null;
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

    private Object switchContent() {
        switch (session.page) {
            case CHRONICLE_DIFF:
                return session.diffSelection;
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
        dateBar = null;
        if (session.page == JournalSession.Page.CHRONICLE
                || (session.isAsOf() && session.page != JournalSession.Page.SETTINGS)) {
            dateBar = new ChronicleBar(ui, session);
        }
        switch (session.page) {
            case CHRONICLE_DIFF:
                header(R.string.chronicle_diff);
                diffPage = new ChronicleDiffPage(ui, session);
                return diffPage;
            case ENTRY:
                header(R.string.entry);
                if (!session.isAsOf()) {
                    toolbarAction(R.string.edit, R.drawable.ic_write, session::openEditor);
                }
                return new EntryPage(ui, session);
            case EDITOR:
                header(session.draft.base == null ? R.string.new_entry : R.string.edit_entry);
                toolbarAction(R.string.save, R.drawable.ic_check, () -> {
                    hideKeyboard();
                    session.save();
                });
                editor = new EntryEditor(ui, session, this::choosePhoto, this::chooseTextFile);
                return editor;
            case HISTORY:
                header(R.string.history);
                toolbarAction(R.string.share_action, R.drawable.ic_share, session::openShare);
                return new HistoryPage(ui, session);
            case REVISIT:
                header(R.string.revisit_title);
                if (session.revisitDraft != null) {
                    toolbarAction(R.string.save, R.drawable.ic_check, () -> {
                        hideKeyboard();
                        session.saveRevisit();
                    });
                }
                revisitPage = new RevisitPage(ui, session);
                return revisitPage;
            case SHARE:
                header(R.string.share_card);
                toolbarAction(R.string.share_action, R.drawable.ic_share, session::prepareShare);
                sharePage = new SharePage(ui, session);
                return sharePage;
            case SETTINGS:
                header(R.string.settings);
                settingsPage = new SettingsPage(ui, access, language, selection -> {
                    selection.save(this);
                    recreate();
                }, recaps, this::changeRecapFrequency, () -> MemoryRecapNotifications.enable(this, RECAP_NOTIFICATIONS),
                        new HistoryBackupSettings(ui, session::checkExport, this::chooseHistoryImport,
                                this::chooseHistoryRepair, this::resumeHistoryImport),
                        this::openGitHubProject);
                return settingsPage;
            case CHRONICLE:
            default:
                return chroniclePage();
        }
    }

    private View chroniclePage() {
        header(session.isAsOf() ? R.string.chronicle : R.string.app_name);
        Button firstEntry = null;
        if (session.ready && !session.isAsOf()) {
            if (session.chronicle.isEmpty()) {
                firstEntry = ui.withIcon(ui.button(R.string.new_entry, true, session::openEditor), R.drawable.ic_write);
                primaryAction = firstEntry;
            } else {
                toolbarAction(R.string.new_action, R.drawable.ic_plus, session::openEditor);
                primaryAction.setContentDescription(getString(R.string.new_entry));
            }
        }
        settingsAction = addToolbarIcon(R.drawable.ic_settings, R.string.settings, session::openSettings);
        return new TimelinePage(ui, session, session.isAsOf() ? null : dateBar, firstEntry);
    }

    private void renderRecap(boolean zoneChanged) {
        MemoryRecapController.Recap recap = session.ready ? recaps.pending() : null;
        if (recap != renderedRecap || zoneChanged) {
            renderedRecap = recap;
            recapSlot.removeAllViews();
            recapCard = recap == null ? null : new MemoryRecapCard(ui, recap, () -> openRecap(recap),
                    () -> recaps.dismiss(recap.id));
            if (recapCard != null) {
                recapSlot.addView(recapCard, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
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
        if (session.hasUnsavedChanges()) {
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

    private void header(int title) {
        toolbar.removeAllViews();
        primaryAction = null;
        settingsAction = null;
        boolean home = session.page == JournalSession.Page.CHRONICLE;
        toolbar.setPaddingRelative(ui.dp(home ? 18 : 6), ui.dp(8), ui.dp(home ? 8 : 16), ui.dp(8));
        if (home) {
            ImageView mark = new ImageView(this);
            mark.setImageResource(R.drawable.ic_book);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            toolbar.addView(mark, new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)));
        } else {
            addToolbarIcon(R.drawable.ic_back, R.string.back, this::goBack);
        }
        TextView heading = ui.heading(getString(title), home ? 24 : 21);
        if (home) {
            heading.setTextColor(ui.accent);
        }
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        ui.addWeighted(toolbar, heading, home ? 9 : 5);
    }

    private void toolbarAction(int label, int icon, Runnable onClick) {
        primaryAction = ui.withIcon(ui.button(label, true, onClick), icon);
        if (ui.narrow) {
            primaryAction.setText(null);
            primaryAction.setContentDescription(getString(label));
            primaryAction.setTooltipText(getString(label));
            primaryAction.setCompoundDrawablePadding(0);
        }
        ui.addCompact(toolbar, primaryAction, 8);
    }

    private ImageButton addToolbarIcon(int icon, int label, Runnable onClick) {
        ImageButton button = ui.iconButton(icon, label, onClick);
        toolbar.addView(button, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        return button;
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

    private void chooseTextFile() {
        hideKeyboard();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .setType("text/plain");
        chooseDocument(picker, PICK_TEXT_FILE);
    }

    private void createTextFile(TextFile file) {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, file.attachment().name());
        // Keep the exact copy being read, even if the user was previewing an unsaved draft.
        pendingTextFileCopy = file.bytes();
        if (!chooseDocument(create, EXPORT_TEXT_FILE)) {
            pendingTextFileCopy = null;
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

    private void resumeHistoryImport() {
        HistoryTransfer result = session.historyTransfer;
        if (result.passwordSource != null) {
            PasswordForm.showBackupDialog(ui, false, result.message,
                    password -> session.importHistory(result.passwordSource, password));
        } else {
            session.importHistory(result.savedCopy);
        }
    }

    private void chooseHistoryRepair() {
        HistoryTransfer result = session.historyTransfer;
        if (session.busy || result == null || result.repair == null) {
            return;
        }
        chooseHistoryFormat(result.repair);
    }

    private void chooseHistoryFormat(HistoryTransfer.Repair repair) {
        if (repair != null && repair.encrypted) {
            // A repaired copy of an encrypted source keeps the original password.
            requestBackupPassword(repair, password -> createHistoryFile(repair, password));
            return;
        }
        LinearLayout content = ui.contentColumn();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(repair == null ? R.string.export_history : R.string.repair_history)
                .setView(ui.scroll(content))
                .setNegativeButton(R.string.cancel, null)
                .create();
        Button encrypt = ui.button(R.string.backup_encrypted, true, () -> {
            dialog.dismiss();
            requestBackupPassword(repair, password -> createHistoryFile(repair, password));
        });
        Button plain = ui.button(R.string.backup_plain, false, () -> {
            dialog.dismiss();
            createHistoryFile(repair, null);
        });
        plain.setFilterTouchesWhenObscured(true);
        ui.add(content, ui.withIcon(encrypt, R.drawable.ic_lock), 0);
        ui.add(content, plain, 10);
        ui.add(content, ui.text(getString(R.string.backup_plain_hint), 14, ui.muted), 8);
        ui.showDialog(dialog);
    }

    private void requestBackupPassword(HistoryTransfer.Repair repair, Consumer<char[]> proceed) {
        boolean existing = repair != null && repair.encrypted;
        PasswordForm.showBackupDialog(ui, !existing,
                existing ? R.string.backup_repair_password : R.string.backup_password_hint, proceed);
    }

    private void createHistoryFile(HistoryTransfer.Repair repair, char[] password) {
        boolean encrypted = password != null;
        String name = repair == null ? "Thenfold-History" : "Thenfold-History-repaired";
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(encrypted ? "application/octet-stream" : "application/zip")
                .putExtra(Intent.EXTRA_TITLE, name + (encrypted ? ".thenfold" : ".zip"));
        int request = repair == null ? (encrypted ? EXPORT_ENCRYPTED_HISTORY : EXPORT_HISTORY)
                : (encrypted ? REPAIR_ENCRYPTED_HISTORY : REPAIR_HISTORY);
        pendingRepair = repair;
        pendingBackupPassword = password;
        if (!chooseDocument(create, request)) {
            clearHistoryDestination();
        }
    }

    private static boolean isHistoryDestination(int request) {
        return request == EXPORT_HISTORY || request == REPAIR_HISTORY
                || request == EXPORT_ENCRYPTED_HISTORY || request == REPAIR_ENCRYPTED_HISTORY;
    }

    private void clearHistoryDestination() {
        AppAccess.erase(pendingBackupPassword);
        pendingBackupPassword = null;
        pendingRepair = null;
    }

    private void saveHistory(int request, Uri uri) {
        HistoryTransfer.Repair repair = pendingRepair;
        if ((request == REPAIR_HISTORY || request == REPAIR_ENCRYPTED_HISTORY) && repair == null) {
            clearHistoryDestination();
            Toast.makeText(this, R.string.error_repair_changed, Toast.LENGTH_LONG).show();
            return;
        }
        char[] password = pendingBackupPassword;
        pendingBackupPassword = null;
        pendingRepair = null;
        Consumer<char[]> save = value -> {
            if (repair == null) {
                session.exportHistory(uri, value);
            } else {
                session.repairHistory(repair, uri, value);
            }
        };
        // Never put passwords in saved state. After recreation the request code still
        // requires encryption, so ask again before writing to the selected document.
        if (password == null && (request == EXPORT_ENCRYPTED_HISTORY || request == REPAIR_ENCRYPTED_HISTORY)) {
            requestBackupPassword(repair, save);
        } else {
            save.accept(password);
        }
    }

    private void chooseHistoryImport() {
        Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        chooseDocument(open, IMPORT_HISTORY);
    }

    private boolean chooseDocument(Intent picker, int requestCode) {
        if (session.busy) {
            return false;
        }
        if (launchPicker(picker, requestCode)) {
            return true;
        }
        Toast.makeText(this, R.string.error_document_picker, Toast.LENGTH_LONG).show();
        return false;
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
            if (session.hasUnsavedChanges()) {
                confirmDiscard(session::back);
                return;
            }
        }
        session.back();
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
