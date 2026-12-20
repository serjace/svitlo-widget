package ua.mk.svitlo;

import android.app.Activity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.ArrayList;

final class QueuePicker {
    static void show(Activity activity, Address a) {
        if (a.queueOnly) {
            activity.startActivity(new android.content.Intent(activity, AddAddressActivity.class)
                    .putExtra(AddAddressActivity.EXTRA_REPLACE,a.domId));
            return;
        }
        Store store = new Store(activity);
        ArrayList<String> options = new ArrayList<>(QueueEvidence.groups(store.cache("q3")).keySet());
        options.add(0, "Автоматично");
        String detail = a.queuesText() + "\n\nЗа замовчуванням перевіряємо адресні записи обленерго. Якщо вони підтверджують іншу чергу, використовуємо її тимчасово. Ручний вибір діє до повернення в автоматичний режим.";
        new MaterialAlertDialogBuilder(activity).setTitle("Черга ГПВ · " + a.name)
                .setMessage(detail).setNegativeButton("Закрити", null)
                .setPositiveButton("Вибрати чергу", (dialog, which) -> {
                    int selected = Math.max(0, options.indexOf(store.choice(a.domId)));
                    new MaterialAlertDialogBuilder(activity).setTitle("ГПВ · " + a.name)
                            .setSingleChoiceItems(options.toArray(new String[0]), selected, (choice, index) -> {
                                store.p.edit().putString("choice_"+a.domId, index == 0 ? "" : options.get(index)).apply();
                                choice.dismiss();
                                activity.recreate();
                                new Thread(() -> Updater.tick(activity.getApplicationContext(), false)).start();
                            }).setNegativeButton("Скасувати", null).show();
                }).show();
    }
}