package com.workschedule.notifications;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final String[] THEMES = {"Как в системе", "Светлая", "Тёмная"};
    private static final int[] SHIFT_FILLS = {R.color.work_fill, R.color.work_fill, R.color.recovery_fill, R.color.off_fill};
    private static final int[] SHIFT_TEXT = {R.color.work_text, R.color.work_text, R.color.rest_text, R.color.rest_text};
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private LocalDate selected = LocalDate.now();
    private YearMonth month = YearMonth.from(selected);
    private ScrollView scroll;
    private boolean settings;
    private final String[] marks = {"Д", "Н", "О", "В"};
    private final String[] shiftNames = {"Дневная смена", "Ночная смена", "Отсыпной", "Выходной"};
    private boolean visible;

    private final Shizuku.OnBinderReceivedListener binderReceived = () -> runOnUiThread(this::sync);
    private final Shizuku.OnBinderDeadListener binderDead = () -> runOnUiThread(this::sync);
    private final Shizuku.OnRequestPermissionResultListener permissionResult = (code, result) ->
        runOnUiThread(this::sync);

    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(base);
        int theme = Automation.prefs(base).getInt("appearance", 0);
        if (theme == 1 || theme == 2) {
            var override = new android.content.res.Configuration();
            override.uiMode = theme == 1 ? android.content.res.Configuration.UI_MODE_NIGHT_NO
                : android.content.res.Configuration.UI_MODE_NIGHT_YES;
            applyOverrideConfiguration(override);
        }
    }

    private void addAppearance(LinearLayout content) {
        var prefs = Automation.prefs(this);
        int current = prefs.getInt("appearance", 0);
        Button theme = action("Тема · " + THEMES[current], getColor(R.color.surface),
            getColor(R.color.ink), () -> new AlertDialog.Builder(this).setTitle("Тема оформления")
                .setSingleChoiceItems(THEMES, current, (dialog, index) -> {
                    dialog.dismiss();
                    if (index != current) {
                        prefs.edit().putInt("appearance", index).apply();
                        recreate();
                    }
                }).setNegativeButton("Отмена", null).show());
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(12);
        content.addView(theme, size);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            selected = LocalDate.parse(state.getString("selected"));
            month = YearMonth.parse(state.getString("month"));
            settings = state.getBoolean("settings");
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("settings", settings);
        state.putString("selected", selected.toString());
        state.putString("month", month.toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        Shizuku.addBinderReceivedListener(binderReceived);
        Shizuku.addBinderDeadListener(binderDead);
        Shizuku.addRequestPermissionResultListener(permissionResult);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
        sync();
        if (Automation.prefs(this).getBoolean("active", false)) requestScheduleNotification();
    }

    private void requestScheduleNotification() {
        var prefs = Automation.prefs(this);
        if (!prefs.getBoolean("askedScheduleNotification", false)
            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            prefs.edit().putBoolean("askedScheduleNotification", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 52);
        }
    }

    @Override protected void onStop() {
        visible = false;
        Shizuku.removeBinderReceivedListener(binderReceived);
        Shizuku.removeBinderDeadListener(binderDead);
        Shizuku.removeRequestPermissionResultListener(permissionResult);
        super.onStop();
    }

    private void sync() {
        if (visible) ScheduleService.syncLifetime(this);
        Automation.reconcile(this, () -> { if (visible) render(); });
    }

    private void render() {
        int position = scroll == null ? 0 : scroll.getScrollY();
        ShiftPlan plan = Automation.plan(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(getColor(R.color.page));
        LinearLayout shell = column();
        shell.setBackgroundColor(getColor(R.color.page));
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int width = getWindowManager().getCurrentWindowMetrics().getBounds().width() - bars.left - bars.right;
            int margin = Math.max(0, (width - dp(680)) / 2);
            view.setPadding(bars.left + margin, bars.top, bars.right + margin, bars.bottom);
            return insets;
        });
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = column();
        content.setPadding(dp(16), dp(12), dp(16), dp(14));
        scroll.addView(content);
        LinearLayout title = row();
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(0, 0, 0, dp(12));
        title.addView(label(settings ? "Настройки" : "Мои смены", 31, getColor(R.color.ink), true), weight(1));
        if (!settings) title.addView(action("Сегодня", getColor(R.color.surface), getColor(R.color.ink), () -> {
            selected = LocalDate.now();
            month = YearMonth.from(selected);
            render();
        }));
        content.addView(title);

        if (settings) {
            addAppearance(content);
            addAutomation(content, plan);
            if (plan != null) addHours(content, plan);
        } else {
            addSelected(content, plan);
            addCalendar(content, plan);
            content.addView(action("Настроить уведомления", getColor(R.color.surface), getColor(R.color.ink), () -> switchPage(true)));
        }
        LinearLayout navigation = row();
        navigation.setBackgroundColor(getColor(R.color.surface));
        navigation.setPadding(dp(12), dp(6), dp(12), dp(6));
        for (boolean destination : new boolean[]{false, true}) {
            Button tab = action(destination ? "Настройки" : "Календарь",
                destination == settings ? getColor(R.color.accent_surface) : getColor(R.color.surface), getColor(R.color.ink), () -> switchPage(destination));
            tab.setSelected(destination == settings);
            navigation.addView(tab, weight(1));
        }
        shell.addView(navigation);
        setContentView(shell);
        ScrollView current = scroll;
        current.post(() -> current.scrollTo(0, position));
    }

    private void switchPage(boolean destination) {
        if (settings == destination) return;
        settings = destination;
        scroll = null;
        render();
    }

    @Override public void onBackPressed() {
        if (settings) switchPage(false);
        else super.onBackPressed();
    }

    private void addCalendar(LinearLayout content, ShiftPlan plan) {
        LinearLayout card = card(content);
        LinearLayout heading = row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        Button previous = action("‹", getColor(R.color.page), getColor(R.color.accent), () -> moveMonth(-1));
        previous.setContentDescription("Предыдущий месяц");
        Button next = action("›", getColor(R.color.page), getColor(R.color.accent), () -> moveMonth(1));
        previous.setTextSize(25);
        next.setTextSize(25);
        next.setContentDescription("Следующий месяц");

        String monthTitle = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", RU));
        monthTitle = monthTitle.substring(0, 1).toUpperCase(RU) + monthTitle.substring(1);
        TextView caption = label(monthTitle, 18, getColor(R.color.ink), true);
        caption.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        heading.addView(caption, weight(1));
        heading.addView(previous, new LinearLayout.LayoutParams(dp(48), dp(48)));
        heading.addView(next, new LinearLayout.LayoutParams(dp(48), dp(48)));
        card.addView(heading);

        LinearLayout weekdays = row();
        for (String weekday : new String[]{"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"}) {
            TextView day = label(weekday, 12, getColor(R.color.muted), true);
            day.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams size = weight(1);
            size.height = -2;
            day.setMinHeight(dp(30));
            weekdays.addView(day, size);
        }
        card.addView(weekdays);

        LocalDate first = month.atDay(1);
        LocalDate date = first.minusDays(first.getDayOfWeek().getValue() - 1L);
        do {
            LinearLayout week = row();
            for (int i = 0; i < 7; i++) {
                week.addView(dayCell(date, plan), cellSize());
                date = date.plusDays(1);
            }
            card.addView(week);
        } while (!date.isAfter(month.atEndOfMonth()));

        if (plan == null) return;
        LinearLayout legend = row();
        legend.setPadding(0, dp(10), 0, 0);
        var config = getResources().getConfiguration();
        boolean wrapLegend = Math.min(config.screenWidthDp, 680) < 330 * config.fontScale;
        for (ShiftPlan.Shift shift : ShiftPlan.Shift.values()) {
            int index = shift.ordinal();
            if (wrapLegend && index == 2) {
                card.addView(legend);
                legend = row();
                legend.setPadding(0, dp(4), 0, 0);
            }
            TextView tag = label(shift.label, 12, getColor(SHIFT_TEXT[index]), true);
            tag.setGravity(Gravity.CENTER);
            tag.setBackground(shape(getColor(SHIFT_FILLS[index]), 8, getColor(SHIFT_FILLS[index])));
            LinearLayout.LayoutParams size = weight(1);
            size.height = -2;
            tag.setMinHeight(dp(28));
            size.setMargins(dp(2), 0, dp(2), 0);
            legend.addView(tag, size);
        }
        card.addView(legend);
    }

    private View dayCell(LocalDate date, ShiftPlan plan) {
        boolean inMonth = YearMonth.from(date).equals(month);
        boolean chosen = date.equals(selected);
        boolean today = date.equals(LocalDate.now());
        ShiftPlan.Shift shift = plan == null ? null : plan.shift(date);
        int color = inMonth && shift != null ? getColor(SHIFT_FILLS[shift.ordinal()]) : getColor(R.color.surface);
        int textColor = !inMonth || shift == null ? getColor(R.color.muted) : getColor(SHIFT_TEXT[shift.ordinal()]);
        LinearLayout cell = column();
        TextView number = label(Integer.toString(date.getDayOfMonth()), 16, textColor, true);
        number.setGravity(Gravity.CENTER);
        cell.addView(number);
        if (shift != null && inMonth) {
            TextView mark = label(marks[shift.ordinal()], 10, textColor, true);
            mark.setGravity(Gravity.CENTER);
            cell.addView(mark);
        }
        cell.setMinimumHeight(dp(48));
        cell.setGravity(Gravity.CENTER);
        GradientDrawable fill = shape(color, 10, today ? getColor(R.color.accent) : color);
        if (chosen) fill.setStroke(dp(2), getColor(R.color.ink));
        cell.setBackground(new RippleDrawable(ColorStateList.valueOf(getColor(R.color.ripple)), fill, null));
        cell.setContentDescription(date.format(DateTimeFormatter.ofPattern("d MMMM", RU))
            + (shift == null ? "" : ", " + shift.label) + (today ? ", сегодня" : ""));
        cell.setFocusable(true);
        cell.setSelected(chosen);
        cell.setOnClickListener(view -> {
            selected = date;
            month = YearMonth.from(date);
            render();
        });
        return cell;
    }

    private void addSelected(LinearLayout content, ShiftPlan plan) {
        LinearLayout hero = column();
        hero.setBackground(shape(0xff252b46, 22, 0xff252b46));
        hero.setClipToOutline(true);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(12);
        content.addView(hero, size);
        ShiftPlan.Shift shift = plan == null ? null : plan.shift(selected);
        LinearLayout banner = row();
        banner.setGravity(Gravity.CENTER_VERTICAL);
        hero.addView(banner);
        LinearLayout text = column();
        text.setPadding(dp(18), dp(14), dp(2), dp(12));
        String date = selected.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", RU));
        text.addView(label(date.substring(0, 1).toUpperCase(RU) + date.substring(1),
            13, 0xffd5d8e9, false));
        TextView heading = label(shift == null ? "Твой график 2/2" : shiftNames[shift.ordinal()],
            24, Color.WHITE, true);
        heading.setPadding(0, dp(4), 0, dp(3));
        text.addView(heading);
        String detail = plan == null ? "Укажи свою смену на выбранную дату." : switch (shift) {
            case DAY -> CLOCK.format(plan.dayStart()) + " — " + CLOCK.format(plan.dayEnd());
            case NIGHT -> CLOCK.format(plan.nightStart()) + " — " + CLOCK.format(plan.nightEnd()) + " завтра";
            case RECOVERY -> "Конец ночной в " + CLOCK.format(plan.nightEnd());
            case OFF -> "Свободный день";
        };
        text.addView(label(detail, 14, 0xffebeafa, false));
        banner.addView(text, weight(3));
        banner.addView(new ShiftLandscape(this, shift), weight(1));
        Button edit = action(plan == null ? "Выбрать смену" : "Изменить цикл", 0xff353b57, Color.WHITE, this::pickShift);
        hero.addView(edit);
    }

    private void addHours(LinearLayout content, ShiftPlan plan) {
        LinearLayout card = card(content);
        card.addView(label("Часы смен", 17, getColor(R.color.ink), true));
        ShiftPlan displayed = plan == null ? defaults(selected) : plan;
        addHourRow(card, "Дневная", displayed.dayStart(), displayed.dayEnd(), false, plan != null);
        addHourRow(card, "Ночная", displayed.nightStart(), displayed.nightEnd(), true, plan != null);
    }

    private void addHourRow(LinearLayout card, String title, LocalTime start, LocalTime end,
                            boolean night, boolean enabled) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(label(title, 14, getColor(R.color.ink), true), weight(1));
        Button startButton = action(CLOCK.format(start), getColor(R.color.page), getColor(R.color.accent), () -> pickHour(night, true, start));
        Button endButton = action(CLOCK.format(end), getColor(R.color.page), getColor(R.color.accent), () -> pickHour(night, false, end));
        startButton.setContentDescription(title + ": начало " + CLOCK.format(start));
        endButton.setContentDescription(title + ": конец " + CLOCK.format(end));
        startButton.setEnabled(enabled);
        endButton.setEnabled(enabled);
        line.addView(startButton);
        line.addView(label("–", 14, getColor(R.color.muted), false));
        line.addView(endButton);
        card.addView(line);
    }

    private void addAutomation(LinearLayout content, ShiftPlan plan) {
        LinearLayout card = card(content);
        var prefs = Automation.prefs(this);
        boolean active = prefs.getBoolean("active", false);
        card.addView(label("Уведомления", 20, getColor(R.color.ink), true));
        var selection = ManagedApps.selected(prefs);
        var names = new java.util.ArrayList<String>();
        for (String pkg : selection) {
            try {
                names.add(getPackageManager().getApplicationInfo(pkg, 0).loadLabel(getPackageManager()).toString());
            } catch (PackageManager.NameNotFoundException missing) {
                names.add(pkg);
            }
        }
        java.util.Collections.sort(names);
        card.addView(label(names.isEmpty() ? "Выбери приложения для работы по графику смен."
            : String.join(", ", names), 14, getColor(R.color.muted), false));
        card.addView(action("Выбрать приложения", getColor(R.color.accent_surface), getColor(R.color.accent), this::pickApps));
        boolean connected = Automation.hasShizuku();
        String status = active || !ManagedApps.originals(prefs).isEmpty()
            ? prefs.getString("status", "Применяем расписание…")
            : "Автоматизация выключена";
        TextView state = label(status, 15, getColor(R.color.ink), false);
        state.setPadding(0, dp(7), 0, dp(6));
        card.addView(state);
        if (active && connected && prefs.getBoolean("remoteArmed", false)) {
            card.addView(label(prefs.getBoolean("remoteWakeAlarm", false)
                ? "График передан Shizuku · будильник установлен"
                : "График передан Shizuku · таймер без пробуждения",
                13, getColor(R.color.muted), false));
        }
        long remoteLast = prefs.getLong("remoteLast", 0);
        if (active && remoteLast != 0) {
            String time = Instant.ofEpochMilli(remoteLast).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("d MMMM, HH:mm", RU));
            card.addView(label("Последнее переключение в Shizuku · " + time + "\n"
                + prefs.getString("remoteResult", ""), 13, getColor(R.color.muted), false));
        }
        long lastDeadline = prefs.getLong("lastDeadline", 0);
        if (active && lastDeadline != 0) {
            String time = Instant.ofEpochMilli(lastDeadline).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("d MMMM, HH:mm", RU));
            String outcome = prefs.getString("lastDeadlineResult", "Проверка…");
            card.addView(label("Последний сигнал расписания · " + time + "\n" + outcome,
                13, getColor(R.color.muted), false));
        }
        long next = prefs.getLong("next", 0);
        if (next != 0) {
            String time = Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("d MMMM, HH:mm", RU));
            card.addView(label("Следующая проверка · " + time, 13, getColor(R.color.muted), false));
        }
        if (active || (!selection.isEmpty() && connected && plan != null)) {
            card.addView(action(active ? "Выключить автоматизацию" : "Включить по графику",
                getColor(R.color.ink), getColor(R.color.surface), () -> {
                    prefs.edit().remove("lastDeadline").remove("remoteLast").remove("remoteArmed").putBoolean("active", !active).apply();
                    sync();
                    if (!active) requestScheduleNotification();
                }));
        } else if (plan == null) {
            card.addView(action("Выбрать смену в календаре", getColor(R.color.ink), getColor(R.color.surface), () -> {
                switchPage(false);
                pickShift();
            }));
        }
        LinearLayout access = card(content);
        access.addView(label("Подключение", 20, getColor(R.color.ink), true));
        connectionRow(access, "Shizuku", connected ? "Подключён" : "Нет доступа", connected);
        if (!connected) access.addView(action("Подключить Shizuku", getColor(R.color.accent_surface), getColor(R.color.accent), this::connectShizuku));
        boolean exact = Automation.exact(this);
        connectionRow(access, "Точные будильники", exact ? "Разрешены" : "Нет доступа", exact);
        if (!exact) {
            access.addView(label("Разреши точные будильники для переключения в минуту начала смены.", 14, getColor(R.color.muted), false));
            access.addView(action("Открыть разрешение", getColor(R.color.accent_surface), getColor(R.color.accent), () -> {
                Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName()));
                openExternal(intent);
            }));
        }
    }

    private void pickApps() {
        var entries = ManagedApps.choices(this);
        if (entries.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Приложения")
                .setMessage("В этом профиле нет приложений с доступной настройкой уведомлений.")
                .setPositiveButton("ОК", null).show();
            return;
        }
        var prefs = Automation.prefs(this);
        var draft = new java.util.HashSet<>(ManagedApps.selected(prefs));
        String[] names = entries.stream().map(ManagedApps.Entry::name).toArray(String[]::new);
        boolean[] checked = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) checked[i] = draft.contains(entries.get(i).pkg());
        new AlertDialog.Builder(this).setTitle("Приложения по графику")
            .setMultiChoiceItems(names, checked, (dialog, index, enabled) -> {
                String pkg = entries.get(index).pkg();
                if (enabled) draft.add(pkg);
                else draft.remove(pkg);
            }).setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить", (dialog, button) -> {
                ManagedApps.select(prefs, draft);
                render();
                sync();
            }).show();
    }

    private void connectionRow(LinearLayout card, String name, String detail, boolean ready) {
        LinearLayout line = row();
        line.setPadding(0, dp(12), 0, dp(6));
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(label(name, 15, getColor(R.color.ink), true), weight(1));
        line.addView(label(detail, 13, ready ? getColor(R.color.ready) : getColor(R.color.attention), true));
        card.addView(line);
    }

    private void openExternal(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException error) {
            new AlertDialog.Builder(this).setMessage("Этот экран недоступен. Открой настройки вручную.")
                .setPositiveButton("ОК", null).show();
        }
    }

    private void connectShizuku() {
        if (Shizuku.pingBinder()) {
            try {
                Shizuku.requestPermission(41);
                return;
            } catch (RuntimeException ignored) {
                // Show the setup steps if access can't be requested.
            }
        }
        Intent manager = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        new AlertDialog.Builder(this).setTitle("Настройка Shizuku")
            .setMessage("Shizuku даёт календарю доступ к переключению уведомлений через ADB. На телефоне подключись к Wi-Fi, включи беспроводную отладку в настройках разработчика и выполни сопряжение по коду из Android. Затем нажми «Запустить» в Shizuku и вернись в календарь. После перезагрузки запуск нужно повторить.")
            .setNegativeButton("Закрыть", null)
            .setNeutralButton("Инструкция", (dialog, button) -> openExternal(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://shizuku.rikka.app/guide/setup/"))))
            .setPositiveButton(manager == null ? "Скачать Shizuku" : "Открыть Shizuku", (dialog, button) ->
                openExternal(manager != null ? manager : new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://shizuku.rikka.app/download/"))))
            .show();
    }

    private void moveMonth(int step) {
        month = month.plusMonths(step);
        selected = month.atDay(Math.min(selected.getDayOfMonth(), month.lengthOfMonth()));
        render();
    }

    private void pickShift() {
        ShiftPlan current = Automation.plan(this);
        final int[] choice = {current == null ? -1 : current.shift(selected).ordinal()};
        AlertDialog picker = new AlertDialog.Builder(this)
            .setTitle("Смена на " + selected.format(DateTimeFormatter.ofPattern("d MMMM", RU)))
            .setSingleChoiceItems(shiftNames, choice[0], (dialog, index) -> {
                choice[0] = index;
                ((AlertDialog)dialog).getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            })
            .setPositiveButton("Применить ко всему циклу", (dialog, button) -> {
                int index = choice[0];
                ShiftPlan previous = Automation.plan(this);
                LocalDate anchor = selected.minusDays(index);
                ShiftPlan revised = previous == null ? defaults(anchor)
                    : new ShiftPlan(anchor, previous.dayStart(), previous.dayEnd(),
                        previous.nightStart(), previous.nightEnd());
                Automation.save(this, revised);
                render();
                sync();
            }).setNegativeButton("Отмена", null).create();
        picker.show();
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(choice[0] >= 0);
    }

    private void pickHour(boolean night, boolean start, LocalTime oldValue) {
        new TimePickerDialog(this, (picker, hour, minute) -> {
            ShiftPlan plan = Automation.plan(this);
            LocalTime value = LocalTime.of(hour, minute);
            try {
                ShiftPlan revised = new ShiftPlan(plan.anchor(),
                    !night && start ? value : plan.dayStart(),
                    !night && !start ? value : plan.dayEnd(),
                    night && start ? value : plan.nightStart(),
                    night && !start ? value : plan.nightEnd());
                Automation.save(this, revised);
                render();
                sync();
            } catch (IllegalArgumentException error) {
                new AlertDialog.Builder(this).setMessage(error.getMessage()).setPositiveButton("ОК", null).show();
            }
        }, oldValue.getHour(), oldValue.getMinute(), true).show();
    }

    private ShiftPlan defaults(LocalDate anchor) {
        return new ShiftPlan(anchor, LocalTime.of(8, 0), LocalTime.of(20, 0),
            LocalTime.of(20, 0), LocalTime.of(8, 0));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        return layout;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout layout = column();
        layout.setPadding(dp(14), dp(14), dp(14), dp(14));
        layout.setBackground(shape(getColor(R.color.surface), 18, getColor(R.color.border)));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(12);
        parent.addView(layout, size);
        return layout;
    }

    private LinearLayout.LayoutParams weight(int weight) {
        return new LinearLayout.LayoutParams(0, -2, weight);
    }

    private LinearLayout.LayoutParams cellSize() {
        LinearLayout.LayoutParams size = weight(1);
        size.height = -2;
        size.setMargins(dp(2), dp(2), dp(2), dp(2));
        return size;
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private RippleDrawable touch(int color, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(getColor(R.color.ripple)), shape(color, radius, stroke), null);
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private Button action(String name, int background, int color, Runnable listener) {
        Button button = new Button(this);
        button.setText(name);
        button.setStateListAnimator(null);
        button.setAllCaps(false);
        button.setTextColor(color);
        button.setTextSize(13);
        button.setMinimumWidth(dp(40));
        button.setMinWidth(dp(40));
        button.setMinHeight(dp(48));
        button.setPadding(dp(10), 0, dp(10), 0);
        button.setBackground(touch(background, 10, background));
        button.setOnClickListener(view -> listener.run());
        return button;
    }
}
