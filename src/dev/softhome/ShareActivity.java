package dev.softhome;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Saves a page that another app shares, such as the one that is open in Chrome, as a bookmark. */
public class ShareActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String address = Links.inText(getIntent().getStringExtra(Intent.EXTRA_TEXT));
        if (address != null) Store.get(this).ui.share(address);
        Toast.makeText(this, address != null ? "Saved in Soft Home's bookmarks" : "There is no web address in that", Toast.LENGTH_LONG).show();
        finish();
    }
}
