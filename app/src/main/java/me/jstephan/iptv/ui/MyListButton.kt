package me.jstephan.iptv.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.jstephan.iptv.R

/** + My list, or ✓ In My list. */
@Composable
fun MyListButton(inMyList: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(onClick = onToggle, modifier = modifier) {
        Icon(
            painterResource(if (inMyList) R.drawable.ic_check else R.drawable.ic_add),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (inMyList) R.string.in_list else R.string.add_to_list))
    }
}
