/** Reusable settings row/widget composables. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.ui.components.tvColors

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        color = tvColors().text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
}

@Composable
fun OptionRow(label: String, selected: Boolean, desc: String? = null, onClick: () -> Unit) {
    val tv = tvColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(if (selected) tv.surfaceAccent else tv.surfaceCode, RoundedCornerShape(3.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(if (selected) "●" else "○", color = if (selected) tv.navActive else tv.dimmed, fontSize = 13.sp, modifier = Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = tv.text, fontSize = 14.sp)
            if (!desc.isNullOrBlank()) Text(desc, color = tv.dimmed, fontSize = 11.sp)
        }
    }
}

@Composable
fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val tv = tvColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = tv.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SizeSlider(label: String, value: Int, hint: String, onChange: (Int) -> Unit) {
    val tv = tvColors()
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = tv.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text("$value%", color = tv.navActive, fontSize = 13.sp)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(SettingsDefaults.normalizeFontScale(it.toInt())) },
            valueRange = SettingsDefaults.FONT_SCALE_MIN.toFloat()..SettingsDefaults.FONT_SCALE_MAX.toFloat(),
            steps = ((SettingsDefaults.FONT_SCALE_MAX - SettingsDefaults.FONT_SCALE_MIN) / SettingsDefaults.FONT_SCALE_STEP) - 1,
            colors = SliderDefaults.colors(
                thumbColor = tv.navActive,
                activeTrackColor = tv.navActive,
                inactiveTrackColor = tv.border
            )
        )
        Text(hint, color = tv.dimmed, fontSize = 11.sp)
    }
}
