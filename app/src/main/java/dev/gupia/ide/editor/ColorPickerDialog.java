package dev.gupia.ide.editor;

import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import dev.gupia.ide.R;
import dev.gupia.ide.util.UiUtils;

/** Small dependency-free color picker using a hex value and preset swatches. */
public final class ColorPickerDialog {

    public interface Listener {
        void onColor(int color);
    }

    private static final int[] PRESETS = {
            0xFF0F1419, 0xFF171D24, 0xFF1F2833, 0xFFE6EDF3, 0xFF8B98A5,
            0xFFF07178, 0xFFF2B84B, 0xFF4DD0A7, 0xFF82AAFF, 0xFFC792EA,
            0xFF7FD88F, 0xFF2D4F67, 0xFFFFFFFF, 0xFF000000, 0xFF00BCD4
    };

    private ColorPickerDialog() {
    }

    public static void show(Context context, int initial, Listener listener) {
        int padding = dp(context, 20);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(padding, padding, padding, 0);

        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(hex(initial));
        input.setSelectAllOnFocus(true);
        root.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View preview = new View(context);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 44));
        previewParams.topMargin = dp(context, 10);
        root.addView(preview, previewParams);
        setSwatch(preview, initial);

        TextView hint = new TextView(context);
        hint.setText("Use #RRGGBB or #AARRGGBB, or pick a preset.");
        hint.setTextColor(context.getColor(R.color.gupia_text_dim));
        hint.setTextSize(11);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(context, 8);
        root.addView(hint, hintParams);

        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(5);
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridParams.topMargin = dp(context, 10);
        root.addView(grid, gridParams);
        for (int preset : PRESETS) {
            View swatch = new View(context);
            setSwatch(swatch, preset);
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = dp(context, 42);
            params.height = dp(context, 42);
            params.setMargins(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4));
            swatch.setOnClickListener(v -> {
                input.setText(hex(preset));
                setSwatch(preview, preset);
            });
            grid.addView(swatch, params);
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle("Choose color")
                .setView(root)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton("Apply", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    int color;
                    try {
                        color = Color.parseColor(input.getText().toString().trim());
                    } catch (IllegalArgumentException e) {
                        UiUtils.toast(context, "Enter a valid color such as #4DD0A7");
                        return;
                    }
                    listener.onColor(color);
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private static void setSwatch(View view, int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(view.getContext(), 8));
        drawable.setStroke(dp(view.getContext(), 1), 0x55FFFFFF);
        view.setBackground(drawable);
    }

    private static String hex(int color) {
        return String.format("#%08X", color);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
