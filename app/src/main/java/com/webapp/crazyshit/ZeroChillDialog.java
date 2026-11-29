package com.webapp.crazyshit;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.TextView;

/** Shared app-owned dialog shell. Keeps AlertDialog's button, list, and listener contract. */
final class ZeroChillDialog {
    private ZeroChillDialog() { }

    /** Opt-in bottom placement; other app dialogs keep their existing presentation. */
    static int bottomWidth(Context context) {
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return Math.min(Math.round(520 * metrics.density), Math.max(1,
                metrics.widthPixels - Math.round(24 * metrics.density)));
    }

    static void anchorBottom(AlertDialog dialog, Context context) {
        android.view.Window window = dialog.getWindow();
        if (window == null) return;
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        android.view.WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.y = Math.round(8 * context.getResources().getDisplayMetrics().density);
        window.setAttributes(attrs);
        if (dialog.isShowing()) window.setLayout(bottomWidth(context), android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static final class Builder extends AlertDialog.Builder {
        private final Context context;
        private boolean destructive;
        private boolean bottom;

        Builder(Context context) {
            super(context, R.style.Theme_ZeroChill_Dialog);
            this.context = context;
            // The platform dialog theme has its own defaults. Reuse the existing
            // app overlay on its context before list indicators are inflated.
            AppearanceTheme.applyAccentOverlay(getContext());
        }

        Builder destructive() { destructive = true; return this; }

        Builder bottom() { bottom = true; return this; }

        @Override public AlertDialog show() {
            if (!bottom) return super.show();
            AlertDialog dialog = create();
            anchorBottom(dialog, context);
            dialog.show();
            anchorBottom(dialog, context);
            return dialog;
        }

        @Override public Builder setPositiveButton(CharSequence label, DialogInterface.OnClickListener action) {
            if (destructive && label != null) {
                SpannableString colored = new SpannableString(label);
                colored.setSpan(new ForegroundColorSpan(0xFFFF9C9C), 0, colored.length(), 0);
                super.setPositiveButton(colored, action);
            } else super.setPositiveButton(label, action);
            return this;
        }

        @Override public AlertDialog create() {
            AlertDialog dialog = super.create();
            if (dialog.getListView() != null) {
                dialog.getListView().setSelector(new android.graphics.drawable.ColorDrawable(
                        ZeroChillUi.color(context, R.color.zc_cyan_container)));
            }
            ZeroChillToast.registerDialog(dialog);
            return dialog;
        }

        @Override public Builder setTitle(CharSequence title) {
            TextView heading = new TextView(context);
            heading.setText(title);
            heading.setTextColor(ZeroChillUi.color(context, R.color.zc_text_primary));
            heading.setTextSize(20);
            heading.setTypeface(null, Typeface.BOLD);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            int horizontal = ZeroChillUi.dimension(context, R.dimen.zc_space_xl);
            int vertical = ZeroChillUi.dimension(context, R.dimen.zc_space_lg);
            heading.setPadding(horizontal, vertical, horizontal, 0);
            super.setCustomTitle(heading);
            return this;
        }

        @Override public Builder setTitle(int titleId) {
            return setTitle(context.getText(titleId));
        }
    }
}
