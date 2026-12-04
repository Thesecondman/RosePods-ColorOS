package dev.rosepods.coloros;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.UUID;

final class CeramicsControls extends LinearLayout {
    final String address;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView status;
    private final Button[] choices = new Button[5];
    private final Runnable timeout = this::onTimeout;
    private String openToken;
    private int confirmed = -1;
    private boolean available;
    private String batteryText = "电量未知";
    private ResultReceiver callback;

    CeramicsControls(Context context, String address) {
        super(context);
        this.address = address;
        setOrientation(VERTICAL);
        status = new TextView(context);
        status.setTextSize(13);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(status);
        for (int row = 0; row < 2; row++) {
            LinearLayout buttons = new LinearLayout(context);
            addView(buttons);
            for (int col = 0; col < 2; col++) {
                int mode = row * 2 + col + 1;
                Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
                button.setMinWidth(0);
                button.setTextSize(13);
                button.setOnClickListener(v -> changeMode(mode));
                buttons.addView(button, new LayoutParams(0, -2, 1f));
                choices[mode] = button;
            }
        }
        render("正在读取耳机状态", false);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        String token = UUID.randomUUID().toString();
        openToken = token;
        confirmed = -1;
        available = false;
        batteryText = "电量未知";
        callback = new ResultReceiver(main) {
            @Override protected void onReceiveResult(int code, Bundle data) {
                if (!token.equals(openToken) || !isAttachedToWindow()) return;
                main.removeCallbacks(timeout);
                confirmed = data.getInt("mode", -1);
                batteryText = data.getString("battery", "电量未知");
                available = code != PanelCommand.DISCONNECTED;
                String message = switch (code) {
                    case PanelCommand.OK -> "";
                    case PanelCommand.DISCONNECTED -> "耳机未连接";
                    default -> "耳机未确认此操作";
                };
                render(message, available);
            }
        };
        render("正在读取耳机状态", false);
        send(PanelCommand.OPEN, 11_000);
    }

    @Override protected void onDetachedFromWindow() {
        main.removeCallbacks(timeout);
        if (openToken != null) {
            try {
                PanelCommand.send(getContext(), address, openToken, PanelCommand.CLOSE, null);
            } catch (RuntimeException ignored) { }
        }
        openToken = null;
        callback = null;
        super.onDetachedFromWindow();
    }

    private void changeMode(int mode) {
        if (!available || openToken == null || mode == confirmed) return;
        render("正在切换至" + RoseProtocol.modeLabel(mode), false);
        send(mode, 5600);
    }

    private void send(int request, long deadline) {
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, deadline);
        try {
            PanelCommand.send(getContext(), address, openToken, request, callback);
        } catch (RuntimeException e) {
            main.removeCallbacks(timeout);
            onTimeout();
        }
    }

    private void onTimeout() { render("耳机未响应", available); }

    private void render(String message, boolean enabled) {
        String info = batteryText + "  ·  " + RoseProtocol.modeLabel(confirmed);
        status.setText(message.isEmpty() ? info : message + "\n" + info);
        for (int i = 1; i <= 4; i++) {
            Button button = choices[i];
            String label = RoseProtocol.modeLabel(i);
            boolean selected = confirmed == i;
            button.setEnabled(enabled);
            button.setSelected(selected);
            button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            button.setText(selected ? "✓ " + label : label);
        }
    }
}
