package org.astravia.android.ui.shell

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.astravia.android.resources.Res
import org.astravia.android.resources.work_title
import org.astravia.android.ui.design.DoubleLineMenuIcon

/** Opens Home from the slot's top-left corner; while Home stays beside the slot, a margin in its place. */
@Composable
fun DrawerButton(onClick: () -> Unit) {
    if (LocalHomeBeside.current) {
        Spacer(Modifier.width(12.dp))
        return
    }
    val desc = stringResource(Res.string.work_title)
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag("drawer.open").semantics { contentDescription = desc },
    ) {
        DoubleLineMenuIcon(color = LocalContentColor.current)
    }
}
