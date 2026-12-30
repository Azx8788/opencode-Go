package io.github.eslamasabry.oc.engine.settings.storage

import io.github.eslamasabry.oc.core.common.Outcome

/**
 * Phase 3.4: opens the system Storage Access Framework picker at the app's private-storage root
 * (`InternalStorageProvider`). The provider itself stays behind `MANAGE_DOCUMENTS`; the person grants access to a
 * folder through the system picker, after the warning in Settings.
 */
public interface InternalStoragePort {
    /** Opens the system tree picker; returns [io.github.eslamasabry.oc.core.common.Failure.Device] when unavailable. */
    public suspend fun openPicker(): Outcome<Unit>
}
