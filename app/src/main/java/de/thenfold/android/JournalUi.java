package de.thenfold.android;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.Revision;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class JournalUi {
    final Context context;
    final int paper;
    final int surface;
    final int ink;
    final int muted;
    final int accent;
    final int accentLight;
    final int border;
    final int photoBackground;
    final boolean narrow;

    private final float density;
    private DateTimeFormatter date;
    private DateTimeFormatter shortDate;
    private DateTimeFormatter time;
    private Dialog activeDialog;
    private boolean secure;

    JournalUi(Context context) {
        this.context = context;
        Configuration config = context.getResources().getConfiguration();
        Locale locale = config.getLocales().get(0);
        narrow = config.screenWidthDp < 320 * config.fontScale;
        ZoneId zone = ZoneId.systemDefault();
        date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).withZone(zone);
        shortDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).withZone(zone);
        time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone);
        density = context.getResources().getDisplayMetrics().density;
        paper = color(R.color.paper);
        surface = color(R.color.surface);
        ink = color(R.color.ink);
        muted = color(R.color.muted);
        accent = color(R.color.accent);
        accentLight = color(R.color.accent_light);
        border = color(R.color.border);
        photoBackground = color(R.color.photo_placeholder);
    }

    boolean updateZone(ZoneId zone) {
        if (zone.equals(date.getZone())) {
            return false;
        }
        date = date.withZone(zone);
        shortDate = shortDate.withZone(zone);
        time = time.withZone(zone);
        return true;
    }

    int dp(int value) {
        return Math.round(density * value);
    }

    int color(int resource) {
        return context.getColor(resource);
    }

    String string(int resource, Object... args) {
        return args.length == 0 ? context.getString(resource) : context.getString(resource, args);
    }

    String date(Revision revision) {
        return date.format(revision.recordedAt());
    }

    String shortDate(Revision revision) {
        return shortDate.format(revision.recordedAt());
    }

    String shortDate(LocalDate date) {
        return shortDate.format(date);
    }

    String time(Revision revision) {
        return time.format(revision.recordedAt());
    }

    String timestamp(Instant recordedAt) {
        return string(R.string.revision_date, shortDate.format(recordedAt), time.format(recordedAt));
    }

    String versionLabel(Revision revision) {
        return string(R.string.version_label, revision.number(), timestamp(revision.recordedAt()));
    }

    String versions(int count) {
        return context.getResources().getQuantityString(R.plurals.version_count, count, count);
    }

    String revisitCount(int count) {
        return context.getResources().getQuantityString(R.plurals.revisit_count, count, count);
    }

    static String trimPreview(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isPreviewWhitespace(text.charAt(start))) {
            start++;
        }
        while (start < end && isPreviewWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean isPreviewWhitespace(char character) {
        // Next Line and zero-width spaces also count as whitespace at the edges of a preview.
        return character <= ' ' || character == '\u0085' || character == '\u200B'
                || Character.isSpaceChar(character);
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setBaselineAligned(false);
        return layout;
    }

    LinearLayout contentColumn() {
        LinearLayout layout = column();
        layout.setPadding(dp(16), dp(12), dp(16), dp(28));
        return layout;
    }

    void panel(LinearLayout layout) {
        layout.setBackground(card(surface, 20));
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));
    }

    void divider(LinearLayout column) {
        View rule = new View(context);
        rule.setBackgroundColor(border);
        column.addView(rule, new LinearLayout.LayoutParams(MATCH_PARENT, dp(1)));
    }

    LinearLayout pair() {
        return narrow ? column() : row();
    }

    ScrollView scroll(LinearLayout content) {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return scroll;
    }

    void add(LinearLayout column, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(top);
        column.addView(child, params);
    }

    void addCompact(LinearLayout layout, View child, int space) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        if (layout.getOrientation() == LinearLayout.VERTICAL) {
            params.topMargin = dp(space);
        } else {
            params.setMarginStart(dp(space));
        }
        layout.addView(child, params);
    }

    void addWeighted(LinearLayout row, View child, int space) {
        if (row.getOrientation() == LinearLayout.VERTICAL) {
            add(row, child, space);
            return;
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        params.setMarginStart(dp(space));
        row.addView(child, params);
    }

    TextView text(CharSequence text, int size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setLineSpacing(dp(2), 1f);
        return view;
    }

    TextView heading(CharSequence text, int size) {
        TextView view = text(text, size, ink);
        view.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        view.setLetterSpacing(-.022f);
        view.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL);
        view.setAccessibilityHeading(true);
        return view;
    }

    TextView section(int title, int icon) {
        TextView view = heading(string(title), 21);
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        view.setCompoundDrawablePadding(dp(10));
        return view;
    }

    TextView prose(String value) {
        TextView view = text(value, 18, ink);
        view.setLineSpacing(dp(4), 1.08f);
        view.setTextIsSelectable(true);
        return view;
    }

    TextView label(CharSequence text) {
        TextView view = text(text, 14, muted);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    EditText textEditor(String value, int hint, Consumer<String> onChange) {
        EditText text = new EditText(context);
        text.setId(View.generateViewId());
        text.setText(value);
        text.setTextColor(ink);
        text.setTextSize(17);
        text.setHint(hint);
        text.setHintTextColor(muted);
        text.setLineSpacing(dp(4), 1.08f);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text.setGravity(Gravity.TOP | Gravity.START);
        styleField(text);
        text.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                onChange.accept(value.toString());
            }

            @Override
            public void afterTextChanged(Editable value) { }
        });
        return text;
    }

    static final class EditorSelection {
        private int start = -1;
        private int end = -1;

        void bind(LinearLayout content, EditText field) {
            content.setFocusableInTouchMode(true);
            if (start >= 0 && end >= 0 && start <= field.length() && end <= field.length()) {
                field.requestFocus();
                field.setSelection(start, end);
            } else {
                content.requestFocus();
            }
            // The field loses focus before Android rebuilds the page on rotation.
            field.setOnFocusChangeListener((view, focused) -> {
                if (!focused) {
                    start = field.getSelectionStart();
                    end = field.getSelectionEnd();
                }
            });
        }
    }

    void styleField(EditText field) {
        GradientDrawable active = shape(surface, 16);
        active.setStroke(dp(2), accent);
        GradientDrawable normal = shape(surface, 16);
        normal.setStroke(dp(1), color(R.color.field_border));
        StateListDrawable outline = new StateListDrawable();
        outline.addState(new int[] {android.R.attr.state_focused}, active);
        outline.addState(new int[0], normal);
        field.setBackgroundTintList(null);
        field.setBackground(outline);
        field.setHighlightColor(color(R.color.selection));
        field.setPadding(dp(16), dp(14), dp(16), dp(14));
    }

    Button button(int text, boolean primary, Runnable click) {
        return button(string(text), primary, click);
    }

    Button button(CharSequence text, boolean primary, Runnable click) {
        Button button = new Button(context);
        button.setText(text);
        button.setTextSize(14);
        button.setTextColor(primary ? color(R.color.on_accent) : accent);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setLetterSpacing(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setStateListAnimator(null);
        button.setBackgroundTintList(null);
        button.setBackground(ripple(primary ? accent : accentLight, primary ? 24 : 15));
        button.setOnClickListener(view -> click.run());
        return button;
    }

    Button withIcon(Button button, int icon) {
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        button.setCompoundDrawableTintList(button.getTextColors());
        button.setCompoundDrawablePadding(dp(7));
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return button;
    }

    Button selector(CharSequence text, Runnable click) {
        Button button = button(text, false, click);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand, 0);
        button.setCompoundDrawablePadding(dp(6));
        return button;
    }

    ImageButton iconButton(int icon, int label, Runnable click) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(icon);
        button.setBackground(ripple(Color.TRANSPARENT, 24));
        button.setContentDescription(string(label));
        button.setOnClickListener(view -> click.run());
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(48));
        return button;
    }

    void setActionEnabled(View action, boolean enabled) {
        if (action != null) {
            action.setEnabled(enabled);
            action.setAlpha(enabled ? 1f : .52f);
        }
    }

    Button settingRow(int icon, Runnable click) {
        Button row = selector("", click);
        row.setTextSize(16);
        row.setTextColor(ink);
        row.setLineSpacing(dp(3), 1f);
        row.setBackground(ripple(Color.TRANSPARENT, 12));
        row.setPadding(0, dp(12), 0, dp(12));
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, R.drawable.ic_expand, 0);
        row.setCompoundDrawablePadding(dp(12));
        return row;
    }

    void setSettingLabel(Button row, int title, String summary) {
        String titleText = string(title);
        SpannableString label = new SpannableString(titleText + "\n" + summary);
        int start = titleText.length() + 1;
        label.setSpan(new RelativeSizeSpan(.875f), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(muted), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        row.setText(label);
    }

    GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    GradientDrawable card(int color, int radius) {
        GradientDrawable shape = shape(color, radius);
        shape.setStroke(dp(1), border);
        return shape;
    }

    RippleDrawable ripple(int color, int radius) {
        int highlight = color == accent ? color(R.color.on_accent) & 0x30FFFFFF : color(R.color.highlight);
        return new RippleDrawable(ColorStateList.valueOf(highlight), shape(color, radius), shape(Color.WHITE, radius));
    }

    void setSecure(boolean secure) {
        this.secure = secure;
    }

    void showDialog(Dialog dialog) {
        dismissDialog();
        if (secure) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        activeDialog = dialog;
        dialog.setOnDismissListener(dismissed -> {
            if (activeDialog == dialog) {
                activeDialog = null;
            }
        });
        dialog.show();
    }

    void dismissDialog() {
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
    }

    void chooseDate(LocalDate initial, boolean throughToday, Consumer<LocalDate> selected) {
        DatePickerDialog dialog = new DatePickerDialog(context,
                (picker, year, month, day) -> selected.accept(LocalDate.of(year, month + 1, day)),
                initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        DatePicker picker = dialog.getDatePicker();
        Configuration configuration = context.getResources().getConfiguration();
        // The picker header initializes with the process locale. Apply the app's selected locale.
        picker.dispatchConfigurationChanged(configuration);
        picker.setFirstDayOfWeek(Calendar.getInstance(configuration.getLocales().get(0)).getFirstDayOfWeek());
        if (throughToday) {
            picker.setMaxDate(System.currentTimeMillis());
            dialog.setButton(DialogInterface.BUTTON_POSITIVE, string(R.string.show_as_of), dialog);
        }
        showDialog(dialog);
    }

    ImageView photo(Path path, int maxSide, ImageView.ScaleType scale, boolean interactive) {
        ImageView view = new ImageView(context);
        view.setBackground(shape(photoBackground, 16));
        view.setClipToOutline(true);
        PhotoPreview.show(view, path, maxSide, scale);
        view.setContentDescription(string(interactive ? R.string.view_photo : R.string.photo));
        if (interactive) {
            view.setForeground(ripple(Color.TRANSPARENT, 16));
            view.setFocusable(true);
            view.setOnClickListener(v -> showPhoto(path));
        }
        return view;
    }

    void addPhoto(LinearLayout parent, Path path, int height, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, dp(height));
        params.topMargin = dp(margin);
        parent.addView(photo(path, 1200, ImageView.ScaleType.FIT_CENTER, true), params);
    }

    private void showPhoto(Path path) {
        FrameLayout frame = new FrameLayout(context);
        frame.setPadding(dp(12), dp(12), dp(12), 0);
        int height = Math.min(580, Math.max(140, context.getResources().getConfiguration().screenHeightDp - 175));
        frame.addView(photo(path, 1600, ImageView.ScaleType.FIT_CENTER, false),
                new ViewGroup.LayoutParams(MATCH_PARENT, dp(height)));
        showDialog(new AlertDialog.Builder(context)
                .setView(frame)
                .setPositiveButton(R.string.close, null)
                .create());
    }
}
