package org.astravia.android

import org.astravia.android.app.AppContainer

internal fun installPush(container: AppContainer) {
    container.push.install(null)
}
