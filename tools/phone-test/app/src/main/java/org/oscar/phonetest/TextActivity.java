package org.oscar.phonetest;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/** A text box to type in. */
public class TextActivity extends Activity {
    public static volatile TextActivity current;
    public EditText box;
    public volatile String text = "";
    public volatile long changedAt;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        box = new EditText(this);
        box.setInputType(InputType.TYPE_CLASS_TEXT);
        box.setPadding(40, 200, 40, 40);
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                text = s.toString();
                changedAt = SystemClock.uptimeMillis();
            }
        });
        setContentView(box);
        box.requestFocus();
    }

    public void showKeyboard() {
        box.requestFocus();
        getSystemService(InputMethodManager.class).showSoftInput(box, 0);
    }
}
