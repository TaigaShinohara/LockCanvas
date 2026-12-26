package com.lockcanvas.fixture;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class SampleActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setText("模擬通知の送信元 " + getIntent().getIntExtra("id", 0));
        label.setTextSize(22);
        setContentView(label);
    }
}
