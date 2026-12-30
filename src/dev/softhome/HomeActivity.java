package dev.softhome;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

public class HomeActivity extends Activity {
    /** Also true behind something that only covers a part of the screen. */
    static boolean visible;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setBackgroundDrawable(null);
        setContentView(new HomeView(this, false));
        startService(new Intent(this, HomeService.class));
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (HomeService.live != null) HomeService.live.front(getPackageName() + "/.HomeActivity");
        else Store.get(this).calm();
    }

    /** A keyboard that another app left open would sit on top and swallow the remote. */
    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
    }
}
