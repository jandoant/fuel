package dev.jandoant.fuel.ui.food

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.jandoant.fuel.ui.theme.FuelColors
import dev.jandoant.fuel.ui.theme.FuelType

/**
 * "Mark as verified" (decision #63): the user checked the values against the label or another source. A verified
 * food gets the VERIFIED badge and ranks with the built-in foods; it stays verified when edited later.
 */
@Composable
fun VerifiedToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Mark as verified", style = FuelType.BodyStrong, color = FuelColors.Ink)
            Text(
                if (checked) "You checked these values. Shown as verified and ranked with the built-in foods."
                else "Turn on once you've checked the values against the label.",
                style = FuelType.Meta, color = FuelColors.Muted,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked, onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = FuelColors.Accent, uncheckedTrackColor = FuelColors.Line,
                uncheckedBorderColor = FuelColors.InputBorder, uncheckedThumbColor = FuelColors.Surface,
            ),
        )
    }
}
