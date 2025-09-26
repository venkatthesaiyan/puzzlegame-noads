package com.targetedapps.androidpuzzlegame;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

public class SettingsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getSupportFragmentManager()
                .beginTransaction()
                .replace(android.R.id.content, new SettingsFragment())
                .commit();
    }

    public static class SettingsFragment extends PreferenceFragmentCompat {
        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            // Load preferences from res/xml/root_preferences.xml
            setPreferencesFromResource(R.layout.activity_settings, rootKey);

            // Handle Privacy Policy click
            Preference privacyPref = findPreference("privacy_policy");
            if (privacyPref != null) {
                privacyPref.setOnPreferenceClickListener(preference -> {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://targetedapps.blogspot.com/2022/09/privacy-policy.html"));
                    startActivity(browserIntent);
                    return true;
                });
            }

            // Handle Back button click
            Preference backPref = findPreference("back_button");
            if (backPref != null) {
                backPref.setOnPreferenceClickListener(preference -> {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/developer?id=TargetedBuzz"));
                    startActivity(browserIntent);
                    return true;
                });
            }

            // Handle Home button click
            Preference homePref = findPreference("home_button");
            if (homePref != null) {
                homePref.setOnPreferenceClickListener(preference -> {
                    Intent intent = new Intent(requireContext(), MainActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                    requireActivity().finish();
                    return true;
                });
            }
        }
    }
}
