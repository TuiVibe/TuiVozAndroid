/** Reusable settings row/widget composables matching TuiVoz web. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.ui.components.tvColors

@Composable
fun SectionTitle(text: String, first: Boolean = false) {
    Text(
        text = text,
        color = tvColors().text,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = if (first) 0.dp else 16.dp, bottom = 4.dp)
    )
}

@Composable
fun HintText(text: String) {
    Text(
        text = text,
        color = tvColors().dimmed,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
fun WarnNote(text: String) {
    val tv = tvColors()
    Text(
        text = text,
        color = tv.text,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .background(Color(0x1FD9A300), RoundedCornerShape(3.dp))
            .border(1.dp, Color(0x33D9A300), RoundedCornerShape(3.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}

@Composable
fun OptionRow(label: String, selected: Boolean, desc: String? = null, onClick: () -> Unit) {
    val tv = tvColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(if (selected) 1.5.dp else 1.dp, if (selected) tv.link else tv.border, RoundedCornerShape(4.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
                .border(1.5.dp, if (selected) tv.link else tv.dimmed, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(Modifier.size(8.dp).background(tv.link, CircleShape))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = tv.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (!desc.isNullOrBlank()) {
                Text(
                    desc,
                    color = tv.dimmed,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
fun CacheNumberRow(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int,
    unit: String,
    onChange: (Int) -> Unit
) {
    val tv = tvColors()
    var dragValue by remember(value) { mutableStateOf<Int?>(null) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = tv.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${dragValue ?: value} $unit", color = tv.link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        val sliderState = rememberSliderState(
            value = value.toFloat(),
            trackRange = min.toFloat()..max.toFloat()
        )
        LaunchedEffect(value) {
            dragValue = null
            if (sliderState.value != value.toFloat()) sliderState.value = value.toFloat()
        }
        Slider(
            state = sliderState,
            onValueChange = { raw ->
                val snapped = (((raw.toInt() - min) / step).toDouble().let { kotlin.math.round(it) } * step + min).toInt()
                val next = snapped.coerceIn(min, max)
                sliderState.value = next.toFloat()
                dragValue = next
            },
            onValueChangeFinished = {
                val next = dragValue
                if (next != null && next != value) onChange(next)
            },
            colors = SliderDefaults.colors(
                thumbColor = tv.link,
                activeTrackColor = tv.link,
                inactiveTrackColor = tv.border
            )
        )
    }
}

@Composable
fun SettingSwitch(label: String, checked: Boolean, desc: String? = null, onChange: (Boolean) -> Unit) {
    val tv = tvColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
            .clickable { onChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = tv.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (!desc.isNullOrBlank()) {
                Text(
                    desc,
                    color = tv.dimmed,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(if (checked) tv.link else tv.surface, RoundedCornerShape(2.dp))
                .border(1.5.dp, if (checked) tv.link else tv.dimmed, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) Text("✓", color = tv.surface, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SizeSlider(label: String, value: Int, hint: String, onChange: (Int) -> Unit) {
    val tv = tvColors()
    var dragValue by remember(value) { mutableStateOf<Int?>(null) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = tv.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${dragValue ?: value}%", color = tv.link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        val sliderState = rememberSliderState(
            value = value.toFloat(),
            steps = ((SettingsDefaults.FONT_SCALE_MAX - SettingsDefaults.FONT_SCALE_MIN) / SettingsDefaults.FONT_SCALE_STEP) - 1,
            trackRange = SettingsDefaults.FONT_SCALE_MIN.toFloat()..SettingsDefaults.FONT_SCALE_MAX.toFloat()
        )
        LaunchedEffect(value) {
            dragValue = null
            if (sliderState.value != value.toFloat()) sliderState.value = value.toFloat()
        }
        Slider(
            state = sliderState,
            onValueChange = { raw ->
                val next = SettingsDefaults.normalizeFontScale(raw.toInt())
                sliderState.value = next.toFloat()
                dragValue = next
            },
            onValueChangeFinished = {
                val next = dragValue
                if (next != null && next != value) onChange(next)
            },
            colors = SliderDefaults.colors(
                thumbColor = tv.link,
                activeTrackColor = tv.link,
                inactiveTrackColor = tv.border
            )
        )
        Text(hint, color = tv.dimmed, fontSize = 12.sp, lineHeight = 18.sp)
    }
}