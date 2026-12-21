/** Shared form controls and field colors matching TuiVoz theme. */
package app.tuivoz.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.settings.LocalTuiVozFontFamily

@Composable
fun tvFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = tvColors().text,
    unfocusedTextColor = tvColors().text,
    focusedBorderColor = tvColors().link,
    unfocusedBorderColor = tvColors().border,
    focusedLabelColor = tvColors().link,
    unfocusedLabelColor = tvColors().dimmed,
    cursorColor = tvColors().link,
    focusedContainerColor = tvColors().surface,
    unfocusedContainerColor = tvColors().surface,
    disabledContainerColor = tvColors().surface,
    errorContainerColor = tvColors().surface
)

@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = false,
    minHeight: Dp? = null,
    monospace: Boolean = false
) {
    val tv = tvColors()
    val fontFamily = LocalTuiVozFontFamily.current
    val fieldFontFamily = if (monospace) FontFamily.Monospace else fontFamily
    val fieldFontSize = if (monospace) 13.sp else 15.sp
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fieldState = rememberTextFieldState(value)
    val latestValue = rememberUpdatedState(value)
    val latestOnValueChange = rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (fieldState.text.toString() != value) {
            val previous = fieldState.selection
            fieldState.edit {
                replace(0, length, value)
                selection = TextRange(
                    previous.start.coerceIn(0, value.length),
                    previous.end.coerceIn(0, value.length)
                )
            }
        }
    }
    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }.collect { current ->
            if (current != latestValue.value) latestOnValueChange.value(current)
        }
    }
    Column(modifier) {
        if (label != null) {
            Text(
                label,
                color = tv.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        BasicTextField(
            state = fieldState,
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(),
            textStyle = TextStyle(color = tv.text, fontSize = fieldFontSize, fontFamily = fieldFontFamily),
            cursorBrush = SolidColor(tv.link),
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (minHeight != null) Modifier.heightIn(min = minHeight) else Modifier)
                .background(tv.surface, RoundedCornerShape(4.dp))
                .border(1.dp, if (focused) tv.link else tv.border, RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            decorator = TextFieldDecorator { inner ->
                Box(Modifier.fillMaxWidth()) {
                    if (fieldState.text.isEmpty() && placeholder != null) {
                        Text(placeholder, color = tv.dimmed, fontSize = fieldFontSize, fontFamily = fieldFontFamily)
                    }
                    inner()
                }
            }
        )
    }
}

@Composable
fun ChoiceChip(label: String, active: Boolean, onClick: () -> Unit) {
    val tv = tvColors()
    Text(
        text = label,
        color = if (active) tv.onDark else tv.text,
        fontSize = 12.sp,
        modifier = Modifier
            .background(if (active) tv.blockHeaderBg else tv.surfaceAccent, RoundedCornerShape(3.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 5.dp)
    )
}

@Composable
fun TvDropdown(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            shape = RoundedCornerShape(3.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.fillMaxWidth().height(38.dp)
        ) {
            Text(label, color = tv.text, fontSize = 12.sp, maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text, color = if (id == selected) tv.navActive else tv.text, fontSize = 13.sp) },
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}
