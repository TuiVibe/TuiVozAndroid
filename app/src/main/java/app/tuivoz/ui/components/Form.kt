/** Shared form controls and field colors matching TuiVoz theme. */
package app.tuivoz.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun tvFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = tvColors().text,
    unfocusedTextColor = tvColors().text,
    focusedBorderColor = tvColors().navActive,
    unfocusedBorderColor = tvColors().border,
    focusedLabelColor = tvColors().navActive,
    unfocusedLabelColor = tvColors().dimmed,
    cursorColor = tvColors().navActive
)

@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = false,
    minHeight: Dp? = null
) {
    val tv = tvColors()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (minHeight != null) modifier.heightIn(min = minHeight) else modifier,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, fontSize = 12.sp) } },
        singleLine = singleLine,
        textStyle = TextStyle(color = tv.text, fontSize = 14.sp),
        colors = tvFieldColors()
    )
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
