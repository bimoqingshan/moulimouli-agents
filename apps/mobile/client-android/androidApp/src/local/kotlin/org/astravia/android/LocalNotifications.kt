package org.astravia.android

import org.astravia.android.app.AppContainer

internal fun installPush(container: AppContainer, allowed: () -> Boolean) {
    container.installPush(allowed, null)
}
