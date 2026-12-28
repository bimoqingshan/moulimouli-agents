package org.astravia.android.ui

import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.astravia.android.domain.remote.pairing.SettingsSecretStore
import org.astravia.android.data.remote.MemorySessionCache
import org.astravia.android.domain.cloud.CloudChatStore
import org.astravia.android.domain.work.DesktopMirror
import org.astravia.android.domain.work.MirrorPlatform

fun unauthenticatedCloud(scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)): CloudChatStore =
    CloudChatStore(
        secrets = SettingsSecretStore(MapSettings()),
        settings = MapSettings(),
        scope = scope,
    )

/** A desktop mirror with nothing paired and nothing to reach, for tests of other screens. */
fun unpairedMirror(scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)): DesktopMirror =
    DesktopMirror(
        MirrorPlatform(
            settings = MapSettings(),
            secrets = SettingsSecretStore(MapSettings()),
            cache = MemorySessionCache(),
            createTransport = { _, _ -> error("this test has no desktop") },
            deviceName = "Test",
            now = { 0L },
        ),
        scope,
    )
