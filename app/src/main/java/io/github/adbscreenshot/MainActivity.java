package io.github.adbscreenshot;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Displays setup instructions and ADB screenshot commands.
 */
public final class MainActivity extends Activity {
    private static final String COMMANDS_TEXT =
            "# 1. Stream PNG directly to host over ADB (recommended):\n"
                    + "adb exec-out cmd window screenshot > screen.png\n\n"
                    + "# 2. Save PNG directly on device storage:\n"
                    + "adb shell cmd window screenshot /sdcard/Pictures/screen.png\n\n"
                    + "# 3. Standard Android screencap (FLAG_SECURE also bypassed):\n"
                    + "adb exec-out screencap -p > screen.png\n"
                    + "adb shell screencap -p /sdcard/Pictures/screen.png";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int pad = (int) (20 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("ADB Screenshot (LSPosed)");
        title.setTextSize(22f);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        TextView info = new TextView(this);
        info.setPadding(0, pad / 2, 0, pad);
        info.setText(
                "Rooted (Magisk + LSPosed):\n"
                        + "1. Enable this module in LSPosed Manager (scope: System Framework & System UI).\n"
                        + "2. Reboot once. Both offline Power + Volume Down and ADB screenshots work.\n\n"
                        + "Non-root (LSPatch + Shizuku):\n"
                        + "Patch a target app APK with LSPatch + this module (supports both Legacy API 82 and Modern Xposed API) "
                        + "for offline Power + Volume Down and adb screencap inside that patched app.\n\n"
                        + "ADB Commands:"
        );
        info.setTextSize(15f);
        root.addView(info);

        TextView cmds = new TextView(this);
        cmds.setText(COMMANDS_TEXT);
        cmds.setTypeface(Typeface.MONOSPACE);
        cmds.setTextSize(13f);
        cmds.setTextIsSelectable(true);
        cmds.setPadding(0, 0, 0, pad);
        root.addView(cmds);

        Button copyBtn = new Button(this);
        copyBtn.setText("Copy ADB Commands");
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("ADB Screenshot Commands", COMMANDS_TEXT));
                Toast.makeText(this, "Copied commands to clipboard", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(copyBtn);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }
}
