# CUTTING OS για Android

Ανοίγει τη ζωντανή σελίδα και της δίνει βήματα και ύπνο από το Health Connect (και βήματα από τον αισθητήρα του κινητού). Μόνο ανάγνωση. Τίποτα δεν φεύγει από τη συσκευή.

- Σελίδα προς Android: `cosNative.postMessage` με `sync`, `ask`, `open`, `install`, `save`, `rem` (ώρες υπενθυμίσεων και τι γράφτηκε σήμερα), `remAsk`, `remTest`, `appInfo`. Απάντηση: `data`, `saved`, `rem`, `go`. Η άλλη άκρη είναι στην ενότητα 16β του `index.html`.
- Οι αλλαγές στη σελίδα φτάνουν μόνες τους. Νέο APK χρειάζεται μόνο όταν αλλάζει αυτός ο φάκελος: ανέβασε `versionCode`.
- Build: `ANDROID_HOME=… COS_KEYSTORE=… COS_KEYSTORE_PASS=… gradle testReleaseUnitTest assembleRelease`. Πάντα με το ίδιο κλειδί, αλλιώς η νέα έκδοση δεν μπαίνει πάνω στην παλιά.
