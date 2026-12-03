package de.lernstift;

import android.app.AlertDialog;
import android.content.Context;
import android.database.SQLException;
import android.graphics.Color;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import java.util.function.Predicate;

import de.lernstift.overlay.R;

final class BoardPicker {
    private final Context context;
    private final Context localized;
    private final BoardStore store;
    private final Consumer<AlertDialog> showDialog;
    private final Predicate<BoardStore.Entry> select;
    private final LongPredicate beforeDelete;
    private final Consumer<BoardStore.Entry> entryChanged;
    private long folder;
    private TextView title;
    private LinearLayout items;
    private AlertDialog dialog;

    BoardPicker(Context context, Context localized, BoardStore store, long folder,
            Consumer<AlertDialog> showDialog, Predicate<BoardStore.Entry> select,
            LongPredicate beforeDelete, Consumer<BoardStore.Entry> entryChanged) {
        this.context = context;
        this.localized = localized;
        this.store = store;
        this.folder = folder;
        this.showDialog = showDialog;
        this.select = select;
        this.beforeDelete = beforeDelete;
        this.entryChanged = entryChanged;
    }

    void show() {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(12));
        content.setBackgroundColor(Color.WHITE);

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button up = button("‹", view -> goUp());
        up.setContentDescription(text(R.string.go_back));
        header.addView(up, new LinearLayout.LayoutParams(dp(48), dp(48)));
        title = new TextView(context);
        title.setTextSize(23);
        title.setTextColor(Color.BLACK);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.START);
        title.setPadding(dp(8), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(header);

        LinearLayout actions = new LinearLayout(context);
        actions.addView(button(text(R.string.new_board), view -> create(false)),
                new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(button(text(R.string.new_folder), view -> create(true)),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(actions);
        content.addView(button(text(R.string.temporary_surface), view -> select(null)));

        ScrollView scroll = new ScrollView(context);
        items = new LinearLayout(context);
        items.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(items);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, dp(Math.min(320,
                context.getResources().getConfiguration().screenHeightDp / 2))));
        dialog = new AlertDialog.Builder(context).setView(content).create();
        refresh();
        showDialog.accept(dialog);
    }

    private void goUp() {
        if (folder != BoardStore.ROOT) {
            perform(() -> {
                BoardStore.Entry entry = store.find(folder);
                folder = entry == null ? BoardStore.ROOT : entry.parent;
                refresh();
            });
        } else {
            dialog.dismiss();
        }
    }

    private void refresh() {
        perform(() -> {
            if (folder != BoardStore.ROOT && store.find(folder) == null) {
                folder = BoardStore.ROOT;
            }
            List<BoardStore.Entry> children = store.children(folder);
            title.setText(path(folder));
            items.removeAllViews();
            for (BoardStore.Entry entry : children) {
                addRow(entry);
            }
            if (children.isEmpty()) {
                TextView empty = new TextView(context);
                empty.setText(text(R.string.empty_folder));
                empty.setTextSize(16);
                empty.setPadding(dp(8), dp(18), dp(8), 0);
                items.addView(empty);
            }
        });
    }

    private String path(long id) {
        List<String> names = new ArrayList<>();
        while (id != BoardStore.ROOT) {
            BoardStore.Entry entry = store.find(id);
            if (entry == null) {
                break;
            }
            names.add(0, entry.name);
            id = entry.parent;
        }
        names.add(0, text(R.string.boards));
        return String.join(" / ", names);
    }

    private void addRow(BoardStore.Entry entry) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);

        Button open = button(entry.name, view -> {
            if (entry.folder) {
                folder = entry.id;
                refresh();
            } else {
                openBoard(entry.id);
            }
        });
        open.setAllCaps(false);
        open.setSingleLine();
        open.setEllipsize(TextUtils.TruncateAt.END);
        open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        open.setCompoundDrawablesRelativeWithIntrinsicBounds(
                entry.folder ? R.drawable.ic_folder : R.drawable.ic_board, 0, 0, 0);
        open.setCompoundDrawablePadding(dp(10));
        row.addView(open, new LinearLayout.LayoutParams(0, dp(54), 1));

        Button more = button("⋮", view -> showMenu(view, entry));
        more.setContentDescription(localized.getString(R.string.entry_options, entry.name));
        row.addView(more, new LinearLayout.LayoutParams(dp(48), dp(54)));
        items.addView(row);
    }

    private void create(boolean isFolder) {
        editName(isFolder ? R.string.new_folder : R.string.new_board, "", name -> {
            long id = store.create(folder, name, isFolder);
            if (isFolder) {
                refresh();
            } else {
                openBoard(id);
            }
        });
    }

    private void openBoard(long id) {
        perform(() -> {
            BoardStore.Entry entry = store.find(id);
            if (entry != null && !entry.folder) {
                select(entry);
            }
        });
    }

    private void select(BoardStore.Entry entry) {
        if (select.test(entry)) {
            dialog.dismiss();
        }
    }

    private void editName(int label, String current, Consumer<String> action) {
        EditText input = new EditText(context);
        input.setSingleLine();
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        input.setHint(text(R.string.entry_name));
        input.setText(current);
        input.setSelection(current.length());
        LinearLayout inset = new LinearLayout(context);
        inset.setPadding(dp(20), 0, dp(20), 0);
        inset.addView(input, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(context).setTitle(text(label)).setView(inset)
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.confirm), null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        input.setError(text(R.string.entry_name_required));
                    } else {
                        perform(() -> {
                            action.accept(name);
                            dialog.dismiss();
                        });
                    }
                }));
        input.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        showDialog.accept(dialog);
    }

    private void showMenu(View anchor, BoardStore.Entry entry) {
        PopupMenu menu = new PopupMenu(context, anchor);
        menu.getMenu().add(text(R.string.rename)).setOnMenuItemClickListener(item -> {
            editName(R.string.rename, entry.name, name -> {
                store.rename(entry, name);
                entryChanged.accept(store.find(entry.id));
                refresh();
            });
            return true;
        });
        menu.getMenu().add(text(R.string.move)).setOnMenuItemClickListener(item -> {
            perform(() -> chooseDestination(entry, BoardStore.ROOT));
            return true;
        });
        menu.getMenu().add(text(R.string.delete)).setOnMenuItemClickListener(item -> {
            perform(() -> confirmDelete(entry));
            return true;
        });
        menu.show();
    }

    private void chooseDestination(BoardStore.Entry moving, long destination) {
        List<BoardStore.Entry> folders = new ArrayList<>();
        for (BoardStore.Entry entry : store.children(destination)) {
            if (entry.folder && entry.id != moving.id) {
                folders.add(entry);
            }
        }
        String[] names = folders.stream().map(entry -> entry.name).toArray(String[]::new);
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle(path(destination))
                .setItems(names, (dialog, index) ->
                        perform(() -> chooseDestination(moving, folders.get(index).id)))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.move_here), (dialog, button) -> perform(() -> {
                    store.move(moving, destination);
                    entryChanged.accept(store.find(moving.id));
                    refresh();
                }));
        if (destination != BoardStore.ROOT) {
            BoardStore.Entry entry = store.find(destination);
            builder.setNeutralButton(text(R.string.go_back),
                    (dialog, button) -> perform(() -> chooseDestination(moving, entry.parent)));
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setEnabled(destination != moving.parent));
        showDialog.accept(dialog);
    }

    private void confirmDelete(BoardStore.Entry entry) {
        if (entry.folder && !store.children(entry.id).isEmpty()) {
            Toast.makeText(context, text(R.string.folder_not_empty), Toast.LENGTH_LONG).show();
            return;
        }
        showDialog.accept(new AlertDialog.Builder(context).setTitle(text(R.string.delete))
                .setMessage(localized.getString(R.string.delete_entry, entry.name))
                .setNegativeButton(text(R.string.cancel), null)
                .setPositiveButton(text(R.string.delete), (dialog, button) -> perform(() -> {
                    if (beforeDelete.test(entry.id)) {
                        store.delete(entry);
                        refresh();
                    }
                })).create());
    }

    private void perform(Runnable action) {
        try {
            action.run();
        } catch (SQLException error) {
            Log.e("Lernstift", "Could not update board library", error);
            Toast.makeText(context, text(R.string.board_storage_error), Toast.LENGTH_LONG).show();
        }
    }

    private Button button(CharSequence label, View.OnClickListener click) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextColor(Color.BLACK);
        button.setOnClickListener(click);
        return button;
    }

    private String text(int resource) {
        return localized.getString(resource);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
