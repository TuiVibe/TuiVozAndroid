/** Filter editor modal (ports web filters/editor.js). */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.filters.FilterCondition
import app.tuivoz.filters.FilterDefs
import app.tuivoz.filters.FilterEngine
import app.tuivoz.filters.UrlRule
import app.tuivoz.filters.UserFilter
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.ui.components.ChoiceChip
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvDropdown
import app.tuivoz.ui.components.parseHexColor
import app.tuivoz.ui.components.tvColors
import app.tuivoz.ui.components.tvFieldColors

private val isoDateRe = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val hexColor6Re = Regex("^#[0-9a-fA-F]{6}$")

@Composable
fun FilterEditorDialog(
    initial: UserFilter?,
    onDismiss: () -> Unit,
    onSave: (UserFilter) -> Unit
) {
    val tv = tvColors()
    val editing = initial != null
    var id by remember { mutableStateOf(initial?.id ?: SettingsDefaults.makeId("f")) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var enabled by remember { mutableStateOf(initial?.enabled ?: true) }
    var scope by remember { mutableStateOf(initial?.scopes?.firstOrNull() ?: "posts") }
    var action by remember { mutableStateOf(initial?.action ?: "hide") }
    var color by remember { mutableStateOf(initial?.color ?: "#ff6600") }
    var join by remember { mutableStateOf(initial?.join ?: "custom") }
    val conditions = remember { mutableStateListOf<FilterCondition>().apply {
        val source = initial?.conditions?.takeIf { it.isNotEmpty() } ?: listOf(FilterEngine.newCondition(scope))
        addAll(source.map { it.copy() })
    } }
    val urls = remember { mutableStateListOf<UrlRule>().apply {
        addAll(initial?.customUrls?.takeIf { it.isNotEmpty() } ?: listOf(UrlRule("", "plain")))
    } }
    var error by remember { mutableStateOf<String?>(null) }

    fun allowedFields() = FilterDefs.fieldsForScope(scope)

    fun normalizeForScope() {
        val allowed = allowedFields()
        for (i in conditions.indices) {
            val c = conditions[i]
            if (c.field !in allowed) {
                val nextField = allowed.firstOrNull() ?: "username"
                val oldKind = FilterDefs.FIELD_DEFS[c.field]?.kind
                val newKind = FilterDefs.FIELD_DEFS[nextField]?.kind
                conditions[i] = if (oldKind != newKind) FilterCondition(nextField, "eq", "contains", c.or, c.value)
                else c.copy(field = nextField)
            }
        }
    }

    fun validate(): String? {
        val allowed = allowedFields()
        if (conditions.isEmpty()) return "Cần ít nhất một điều kiện."
        for (c in conditions) {
            val def = FilterDefs.FIELD_DEFS[c.field] ?: return "Chọn trường dữ liệu cho điều kiện."
            if (c.field !in allowed) return "Trường ${def.label} không hợp lệ với phạm vi đã chọn."
            if (def.kind == "text") {
                val err = FilterEngine.patternError(c.mode.ifBlank { "contains" }, c.value)
                if (err.isNotEmpty()) return "${def.label}: $err"
            } else {
                if (c.value.trim().isEmpty()) return "${def.label}: chưa nhập giá trị."
                if (def.kind == "number" && c.value.trim().toDoubleOrNull() == null) return "${def.label}: giá trị phải là số."
                if (def.kind == "date" && !isoDateRe.matches(c.value.trim())) return "${def.label}: ngày dạng YYYY-MM-DD."
            }
        }
        if (scope == "custom") {
            val valid = urls.filter { it.v.isNotBlank() }
            if (valid.isEmpty()) return "Phạm vi Tự chọn cần ít nhất một URL."
            valid.forEach { rule ->
                val err = FilterEngine.urlRuleError(rule)
                if (err.isNotEmpty()) return "URL: $err"
            }
        }
        return null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tv.contentBg,
        titleContentColor = tv.text,
        textContentColor = tv.text,
        title = { Text(if (editing) "Sửa bộ lọc" else "Thêm bộ lọc") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(80) },
                    label = { Text("Tên bộ lọc") },
                    placeholder = { Text("Ví dụ: Ẩn bài quảng cáo") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = tvFieldColors()
                )
                Spacer(Modifier.height(8.dp))
                Text("Phạm vi tác dụng", color = tv.text, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterDefs.SCOPES.forEach { (sid, label) ->
                        ChoiceChip(label, scope == sid) {
                            scope = sid
                            normalizeForScope()
                        }
                    }
                }
                if (scope == "custom") {
                    Spacer(Modifier.height(6.dp))
                    Text("URL khớp (pathname): Đường dẫn = chứa chuỗi; Wildcard dùng * ?; Regex /re/flags", color = tv.dimmed, fontSize = 11.sp)
                    urls.forEachIndexed { index, rule ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TvDropdown(
                                label = FilterDefs.URL_MODES.firstOrNull { it.first == rule.m }?.second ?: "Đường dẫn",
                                options = FilterDefs.URL_MODES,
                                selected = rule.m,
                                onSelect = { urls[index] = rule.copy(m = it) },
                                modifier = Modifier.width(108.dp)
                            )
                            OutlinedTextField(
                                value = rule.v,
                                onValueChange = { urls[index] = rule.copy(v = it) },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                placeholder = { Text("/t/...") },
                                colors = tvFieldColors()
                            )
                            Text("✕", color = tv.dangerText, modifier = Modifier.clickable { urls.removeAt(index) }.padding(6.dp))
                        }
                    }
                    TvButton("+ Thêm URL", onClick = { urls.add(UrlRule("", "plain")) }, primary = false, small = true)
                }
                Spacer(Modifier.height(8.dp))
                Text("Hành động", color = tv.text, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterDefs.ACTIONS.forEach { (aid, label) ->
                        ChoiceChip(label, action == aid) { action = aid }
                    }
                }
                if (action == "highlight") {
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterDefs.COLOR_PRESETS.forEach { preset ->
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .background(parseHexColor(preset, tv.navActive), CircleShape)
                                    .clickable { color = preset }
                            )
                        }
                        OutlinedTextField(
                            value = color,
                            onValueChange = { color = it.take(20) },
                            modifier = Modifier.width(110.dp),
                            singleLine = true,
                            colors = tvFieldColors()
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Nối điều kiện", color = tv.text, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChoiceChip("Tất cả (AND)", join == "all") { join = "all" }
                    ChoiceChip("Ít nhất (OR)", join == "any") { join = "any" }
                    ChoiceChip("Tuỳ chỉnh", join == "custom") { join = "custom" }
                }
                Spacer(Modifier.height(8.dp))
                Text("Điều kiện lọc", color = tv.text, fontSize = 13.sp)
                conditions.forEachIndexed { index, cond ->
                    val def = FilterDefs.FIELD_DEFS[cond.field] ?: FilterDefs.FIELD_DEFS["username"]!!
                    val allowed = allowedFields()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(tv.surfaceCode, RoundedCornerShape(4.dp))
                            .padding(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (index > 0) {
                                TvDropdown(
                                    label = if (cond.or) "HOẶC" else "VÀ",
                                    options = listOf("and" to "VÀ", "or" to "HOẶC"),
                                    selected = if (cond.or) "or" else "and",
                                    onSelect = { conditions[index] = cond.copy(or = it == "or") },
                                    modifier = Modifier.width(74.dp)
                                )
                            }
                            Text(
                                text = "✕",
                                color = tv.dangerText,
                                modifier = Modifier
                                    .clickable { if (conditions.size > 1) conditions.removeAt(index) }
                                    .padding(4.dp)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TvDropdown(
                            label = def.label,
                            options = allowed.map { it to (FilterDefs.FIELD_DEFS[it]?.label ?: it) },
                            selected = cond.field,
                            onSelect = { newField ->
                                val oldKind = def.kind
                                val newKind = FilterDefs.FIELD_DEFS[newField]?.kind
                                conditions[index] = if (oldKind != newKind) cond.copy(field = newField, op = "eq", mode = "contains")
                                else cond.copy(field = newField)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            val ops = FilterDefs.OPERATORS[def.kind].orEmpty()
                            TvDropdown(
                                label = ops.firstOrNull { it.first == cond.op }?.second ?: cond.op,
                                options = ops,
                                selected = cond.op,
                                onSelect = { conditions[index] = cond.copy(op = it) },
                                modifier = Modifier.weight(1f)
                            )
                            if (def.kind == "text") {
                                TvDropdown(
                                    label = FilterDefs.TEXT_MODES.firstOrNull { it.first == cond.mode }?.second ?: "Chứa",
                                    options = FilterDefs.TEXT_MODES,
                                    selected = cond.mode,
                                    onSelect = { conditions[index] = cond.copy(mode = it) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = cond.value,
                            onValueChange = { conditions[index] = cond.copy(value = it.take(500)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    when {
                                        def.kind == "date" -> "YYYY-MM-DD"
                                        def.kind == "number" -> "vd: 100"
                                        cond.mode == "regex" -> "vd: /(quảng cáo|shopee)/i"
                                        cond.mode == "wildcard" -> "vd: *shopee*"
                                        else -> "vd: từ khoá cần lọc"
                                    },
                                    fontSize = 12.sp
                                )
                            },
                            colors = tvFieldColors()
                        )
                    }
                }
                TvButton("+ Thêm điều kiện", onClick = {
                    conditions.add(FilterEngine.newCondition(scope))
                }, primary = false, small = true)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        colors = androidx.compose.material3.CheckboxDefaults.colors(
                            checkedColor = tv.link,
                            uncheckedColor = tv.dimmed,
                            checkmarkColor = tv.surface
                        )
                    )
                    Text("Bật bộ lọc này", color = tv.text, fontSize = 13.sp)
                }
                if (error != null) {
                    Text(error.orEmpty(), color = tv.dangerText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val err = validate()
                if (err != null) {
                    error = err
                    return@TextButton
                }
                val normalizedColor = color.trim().let { if (hexColor6Re.matches(it)) it else "#ff6600" }
                val filter = UserFilter(
                    id = id,
                    enabled = enabled,
                    name = name.trim(),
                    scopes = listOf(scope),
                    action = action,
                    color = normalizedColor,
                    join = join,
                    conditions = conditions.toList(),
                    customUrls = if (scope == "custom") urls.filter { it.v.isNotBlank() } else emptyList()
                )
                val normalized = FilterEngine.normalizeFilter(FilterEngine.toJson(filter))
                if (normalized == null) {
                    error = "Bộ lọc không hợp lệ."
                } else {
                    onSave(normalized)
                }
            }) { Text(if (editing) "Lưu thay đổi" else "Thêm bộ lọc") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}
