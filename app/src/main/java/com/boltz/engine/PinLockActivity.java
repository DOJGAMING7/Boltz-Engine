package com.boltz.engine;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 4-digit PIN lock. No fingerprint/biometric.
 * Modes: unlock (default), setup, change, remove.
 */
public class PinLockActivity extends Activity {
    public static final String EXTRA_MODE = "mode";
    public static final String MODE_UNLOCK = "unlock";
    public static final String MODE_SETUP = "setup";
    public static final String MODE_CHANGE = "change";
    public static final String MODE_REMOVE = "remove";

    private static final String TAG = "PIN";

    private String mode = MODE_UNLOCK;
    private int step;
    private String firstPin;

    private TextView title;
    private TextView subtitle;
    private TextView status;
    private final TextView[] dots = new TextView[4];
    private final StringBuilder entered = new StringBuilder();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pin_lock);

        String requested = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_MODE);
        if (MODE_SETUP.equals(requested) || MODE_CHANGE.equals(requested)
                || MODE_REMOVE.equals(requested)) {
            mode = requested;
        }

        title = findViewById(R.id.pin_title);
        subtitle = findViewById(R.id.pin_subtitle);
        status = findViewById(R.id.pin_status);
        dots[0] = findViewById(R.id.pin_dot1);
        dots[1] = findViewById(R.id.pin_dot2);
        dots[2] = findViewById(R.id.pin_dot3);
        dots[3] = findViewById(R.id.pin_dot4);

        buildKeypad();
        findViewById(R.id.pin_cancel).setOnClickListener(v -> {
            if (MODE_UNLOCK.equals(mode)) {
                finishAffinity();
            } else {
                finish();
            }
        });

        updateStepUi();
    }

    private void buildKeypad() {
        LinearLayout container = findViewById(R.id.keypad_container);
        String[][] rows = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"CLR", "0", "DEL"}
        };
        for (String[] row : rows) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(6);
            rowLayout.setLayoutParams(rowParams);
            container.addView(rowLayout);
            for (String label : row) {
                Button button = new Button(this);
                button.setText(label);
                button.setTextSize(20);
                button.setTypeface(Typeface.DEFAULT_BOLD);
                button.setTextColor(Color.WHITE);
                button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                        Color.parseColor("#222222")));
                LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                buttonParams.leftMargin = dp(3);
                buttonParams.rightMargin = dp(3);
                button.setLayoutParams(buttonParams);
                button.setOnClickListener(v -> onKey(label));
                rowLayout.addView(button);
            }
        }
    }

    private void onKey(String label) {
        if ("CLR".equals(label)) {
            entered.setLength(0);
            updateDots();
            return;
        }
        if ("DEL".equals(label)) {
            if (entered.length() > 0) {
                entered.deleteCharAt(entered.length() - 1);
            }
            updateDots();
            return;
        }
        if (entered.length() >= 4) {
            return;
        }
        entered.append(label);
        updateDots();
        if (entered.length() == 4) {
            String pin = entered.toString();
            entered.setLength(0);
            onPinComplete(pin);
        }
    }

    private void onPinComplete(String pin) {
        if (MODE_UNLOCK.equals(mode)) {
            if (BoltzSettings.verifyPin(this, pin)) {
                BoltzSettings.sessionUnlocked = true;
                BoltzLog.i(TAG, "unlock success");
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
                finish();
            } else {
                status.setText("Wrong PIN. Try again.");
                BoltzLog.w(TAG, "unlock failed (wrong PIN)");
                updateDots();
            }
            return;
        }

        if (MODE_REMOVE.equals(mode)) {
            if (BoltzSettings.verifyPin(this, pin)) {
                BoltzSettings.clearPin(this);
                BoltzLog.i(TAG, "PIN removed");
                Toast.makeText(this, "PIN lock removed", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                status.setText("Wrong PIN. Try again.");
                updateDots();
            }
            return;
        }

        if (MODE_CHANGE.equals(mode) && step == 0) {
            if (!BoltzSettings.verifyPin(this, pin)) {
                status.setText("Wrong current PIN. Try again.");
                updateDots();
                return;
            }
            step = 1;
            status.setText("");
            updateStepUi();
            return;
        }

        // SETUP (step 0 -> confirm step 1) and CHANGE (step 1 -> confirm step 2).
        if (firstPin == null) {
            firstPin = pin;
            step = 1;
            status.setText("");
            updateStepUi();
            return;
        }
        if (firstPin.equals(pin)) {
            BoltzSettings.setPin(this, pin);
            BoltzLog.i(TAG, "PIN saved (" + mode + ")");
            Toast.makeText(this, "PIN saved", Toast.LENGTH_SHORT).show();
            finish();
        } else {
            status.setText("PINs do not match. Start again.");
            firstPin = null;
            step = MODE_CHANGE.equals(mode) ? 0 : 0;
            if (MODE_CHANGE.equals(mode)) {
                // Re-verify current PIN before trying a new one again.
                step = 0;
            }
            updateDots();
            updateStepUi();
        }
    }

    private void updateStepUi() {
        updateDots();
        if (MODE_UNLOCK.equals(mode)) {
            title.setText("APP LOCK");
            subtitle.setText("Enter your 4-digit PIN");
        } else if (MODE_REMOVE.equals(mode)) {
            title.setText("REMOVE PIN");
            subtitle.setText("Enter your current 4-digit PIN");
        } else if (MODE_CHANGE.equals(mode) && step == 0) {
            title.setText("CHANGE PIN");
            subtitle.setText("Enter your current 4-digit PIN");
        } else if (firstPin == null) {
            title.setText(MODE_CHANGE.equals(mode) ? "CHANGE PIN" : "SET PIN");
            subtitle.setText("Enter a new 4-digit PIN");
        } else {
            title.setText(MODE_CHANGE.equals(mode) ? "CHANGE PIN" : "SET PIN");
            subtitle.setText("Enter the same PIN again to confirm");
        }
    }

    private void updateDots() {
        for (int i = 0; i < dots.length; i++) {
            dots[i].setText(i < entered.length() ? "●" : "○");
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
