package com.novaplayer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ActionIcon(
    image: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick, Modifier.size(48.dp), enabled = enabled) {
        Icon(image, contentDescription = label)
    }
}

@Composable
internal fun PageTitle(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp)
            .padding(start = if (onBack == null) 22.dp else 6.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) ActionIcon(Icons.AutoMirrored.Filled.ArrowBack, "返回", onClick = onBack)
        Text(
            title, Modifier.weight(1f).semantics { heading() },
            style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
internal fun SearchHeader(query: String, hint: String, onChange: (String) -> Unit, close: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ActionIcon(Icons.AutoMirrored.Filled.ArrowBack, "退出搜索", onClick = close)
        BasicTextField(
            value = query, onValueChange = onChange,
            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            decorationBox = { input ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(28.dp))
                    .padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                    if (query.isNotEmpty()) ActionIcon(Icons.Default.Clear, "清空搜索") {
                        onChange("")
                        focus.requestFocus()
                    }
                }
            },
        )
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun FilterStrip(labels: List<String>, index: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val inset = if (LocalDensity.current.fontScale >= 1.6f) 12.dp else 18.dp
    Row(Modifier.padding(horizontal = 20.dp).selectableGroup().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        labels.forEachIndexed { i, title ->
            val selected = i == index
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(26.dp))
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, Modifier.background(if (selected) colors.primary else colors.surfaceContainer,
                    RoundedCornerShape(24.dp)).padding(horizontal = inset, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun EmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(76.dp)
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(24.dp)).padding(18.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.height(20.dp))
        Text(title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(description, Modifier.widthIn(max = 360.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        action()
    }
}

@Composable
internal fun PrimaryAction(icon: ImageVector, title: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.heightIn(min = 50.dp),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)) {
        Icon(icon, null, Modifier.size(21.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 16.sp)
    }
}

@Composable
internal fun OptionRow(
    image: ImageVector,
    title: String,
    detail: String? = null,
    destructive: Boolean = false,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(image, null, Modifier.size(24.dp), tint = if (destructive) colors.error else colors.primary)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = if (destructive) colors.error else colors.onSurface)
            if (detail != null) {
                Spacer(Modifier.height(3.dp))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActionSheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(title, Modifier.padding(start = 22.dp, end = 22.dp, bottom = 14.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            content()
        }
    }
}

@Composable
internal fun ConfirmAction(
    title: String,
    message: String,
    action: String,
    dismiss: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = accept) { Text(action, color = MaterialTheme.colorScheme.error) }
        })
}

@Composable
internal fun ErrorNotice(message: String, retry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()
        .background(colors.errorContainer, RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f).heightIn(max = 96.dp).verticalScroll(rememberScrollState())
            .padding(vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = colors.onErrorContainer)
        TextButton(onClick = retry) { Text("重试", color = colors.onErrorContainer) }
    }
}
