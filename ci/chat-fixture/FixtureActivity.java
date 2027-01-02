package com.tencent.mm;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import android.view.ViewGroup;

/** Synthetic CI-only chat. Never linked into the delivered APK. */
public class FixtureActivity extends Activity {
    @Override public void onCreate(Bundle state) { super.onCreate(state); render(getIntent()); }
    @Override public void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); render(intent); }
    private int dp(int n) { return (int)(n*getResources().getDisplayMetrics().density+0.5f); }
    private TextView label(String value, int size) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(size); v.setTextColor(Color.BLACK);
        v.setGravity(Gravity.CENTER_VERTICAL); v.setPadding(dp(8),0,dp(8),0);
        return v;
    }
    private void render(Intent intent) {
        LinearLayout page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.WHITE);
        if(intent.getBooleanExtra("emptyTree",false)){
            page.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            page.addView(new android.view.View(this));
            setContentView(page);
            return;
        }
        if(intent.getBooleanExtra("search", false)){
            EditText search = new EditText(this); search.setHint("搜索");
            page.addView(search,new LinearLayout.LayoutParams(-1,dp(54)));
            page.addView(label("不应该读取的搜索结果",18)); setContentView(page); return;
        }
        LinearLayout header=new LinearLayout(this);
        TextView title=label("甲",20); title.setGravity(Gravity.CENTER);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(56),1));
        TextView detail=label("聊天信息",14); detail.setContentDescription("聊天信息");
        header.addView(detail,new LinearLayout.LayoutParams(dp(86),dp(56)));
        page.addView(header);
        boolean sparse = intent.getBooleanExtra("sparse", false);
        LinearLayout messages=new LinearLayout(this); messages.setOrientation(LinearLayout.VERTICAL);
        page.addView(messages,new LinearLayout.LayoutParams(-1,0,1));
        android.view.View gap=new android.view.View(this);
        messages.addView(gap,new LinearLayout.LayoutParams(-1,dp(115)));
        TextView first=label("今天吃什么",18);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(48)); p.leftMargin=dp(38);
        messages.addView(first,p);
        TextView second=label("晚饭想吃火锅吗",18);
        LinearLayout.LayoutParams p2=new LinearLayout.LayoutParams(-2,dp(48)); p2.leftMargin=dp(38);
        messages.addView(second,p2);
        if (sparse) {
            first.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            second.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            // OEM-like stray editable node: visible well above the true composer,
            // not a search control and not a valid bottom input box.
            EditText stray = new EditText(this);
            stray.setSingleLine(true);
            messages.addView(stray,new LinearLayout.LayoutParams(-1,dp(40)));
        }
        LinearLayout composer = new LinearLayout(this);
        TextView emoji=label("表情",14);
        if (!sparse) composer.addView(emoji,new LinearLayout.LayoutParams(dp(52),dp(48)));
        if (!sparse && !intent.getBooleanExtra("hiddenComposer",false)) {
            EditText input=new EditText(this); input.setSingleLine();
            composer.addView(input,new LinearLayout.LayoutParams(0,dp(48),1));
        } else {
            android.view.View blank=new android.view.View(this);
            composer.addView(blank,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        page.addView(composer); page.setFocusableInTouchMode(true); setContentView(page);
        page.requestFocus();
    }
}