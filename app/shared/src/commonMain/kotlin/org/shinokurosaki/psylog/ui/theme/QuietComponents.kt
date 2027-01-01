package org.shinokurosaki.psylog.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Segmented plate shape: 16dp outer corners, 4dp inner corners. Pair with Arrangement.spacedBy(2.dp). */
fun segmentedRowShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 16.dp
    val inner = 4.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/** Connected segment button shape: full pill when selected; 4dp inner edges otherwise. */
fun connectedSegmentShape(index: Int, count: Int, selected: Boolean): RoundedCornerShape {
    if (selected || count <= 1) return CircleShape
    val inner = 4.dp
    val outer = 999.dp
    return when (index) {
        0 -> RoundedCornerShape(topStart = outer, bottomStart = outer, topEnd = inner, bottomEnd = inner)
        count - 1 -> RoundedCornerShape(topStart = inner, bottomStart = inner, topEnd = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/** Hero Card: 24dp radius, flat tonal Plate fill, zero borders, zero shadows. */
@Composable
fun QuietHeroPlate(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = QLColors.plate,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** Standard flat tonal Plate container (16dp radius, zero border, zero shadow). */
@Composable
fun QuietPlate(
    modifier: Modifier = Modifier,
    subtle: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (subtle) QLColors.plateSubtle else QLColors.plate,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** Quiet segmented list row with optional tap-to-expand disclosure (zero outlines, zero shadows). */
@Composable
fun QuietSegmentedRow(
    index: Int,
    count: Int,
    title: String,
    value: String,
    valueColor: Color = QLColors.inkBlue,
    subtitle: String? = null,
    detail: String? = null,
    expandedInitially: Boolean = false,
    onClick: (() -> Unit)? = null,
    expandedContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = QLColors
    var expanded by remember(expandedInitially) { mutableStateOf(expandedInitially) }
    val shape = segmentedRowShape(index, count)
    val expandable = !detail.isNullOrBlank() || expandedContent != null

    Surface(
        shape = shape,
        color = c.plate,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(enabled = onClick != null || expandable) {
                if (onClick != null) onClick() else if (expandable) expanded = !expanded
            },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium,
                    color = valueColor,
                    maxLines = 1,
                )
            }
            AnimatedVisibility(visible = expanded && expandable) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary,
                        )
                    }
                    expandedContent?.invoke(this)
                }
            }
        }
    }
}

/** Connected Button Group: 2dp gap, full pill morph on selection in Ink Blue. */
@Composable
fun <T> QuietConnectedButtonGroup(
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    inPlate: Boolean = false,
) {
    val c = QLColors
    val unselectedBg = if (inPlate) c.plateSubtle else c.plate
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { idx, item ->
            val isSelected = item == selected
            val shape = connectedSegmentShape(idx, options.size, isSelected)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(shape)
                    .background(if (isSelected) c.inkBlue else unselectedBg)
                    .clickable { onSelect(item) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labelOf(item),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) c.onInkBlue else c.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

/** Selectable quiet pill chip (steps UP to PlateSubtle inside a plate, InkBlueSoft when active). */
@Composable
fun QuietPill(
    text: String,
    highlighted: Boolean = false,
    rose: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val c = QLColors
    val bg = when {
        highlighted -> c.inkBlueSoft
        rose -> c.roseSoft
        else -> c.plateSubtle
    }
    val fg = when {
        highlighted -> c.inkBlue
        rose -> c.rose
        else -> c.inkSecondary
    }
    Surface(
        shape = CircleShape,
        color = bg,
        modifier = if (onClick != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            maxLines = 1,
        )
    }
}

/** Primary pill CTA (Ink Blue fill, 46dp height). Use at most ONE per section. */
@Composable
fun QuietPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = QLColors
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = c.inkBlue,
            contentColor = c.onInkBlue,
            disabledContainerColor = c.plateSubtle,
            disabledContentColor = c.inkTertiary,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
        modifier = modifier.height(46.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Secondary tonal pill CTA (Plate Subtle fill, Ink text, 46dp height). */
@Composable
fun QuietTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = QLColors
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = c.plateSubtle,
            contentColor = c.ink,
            disabledContainerColor = c.plate,
            disabledContentColor = c.inkTertiary,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
        modifier = modifier.height(46.dp),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Destructive delete action ONLY — red strictly means loss. */
@Composable
fun QuietDeleteButton(
    text: String = "删除",
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.textButtonColors(contentColor = QLColors.error),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** Borderless flat tonal input field (steps UP to PlateSubtle when inside a Plate). */
@Suppress("DEPRECATION")
@Composable
fun QuietTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    inPlate: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    isSecret: Boolean = false,
) {
    val c = QLColors
    val bg = if (inPlate) c.plateSubtle else c.plate
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.ink),
        shape = RoundedCornerShape(14.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = bg,
            unfocusedContainerColor = bg,
            disabledContainerColor = bg,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedLabelColor = c.inkBlue,
            unfocusedLabelColor = c.inkTertiary,
            focusedTextColor = c.ink,
            unfocusedTextColor = c.ink,
            cursorColor = c.inkBlue,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun QuietSectionHeading(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = QLColors.ink)
        trailing?.invoke()
    }
}

@Composable
fun QuietEmptyPlate(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    QuietPlate {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = QLColors.inkSecondary)
        if (actionLabel != null && onAction != null) {
            QuietTonalButton(text = actionLabel, onClick = onAction)
        }
    }
}

enum class QuietNavTab(val label: String) {
    RECORDS("记录"),
    CURVE("曲线"),
    LIBRARY("药库"),
    REPORTS("报告"),
    DATA("数据"),
}

/** Floating translucent navigation pill (shadow permitted ONLY on floating chrome). */
@Composable
fun QuietFloatingNavPill(
    selected: QuietNavTab,
    onSelect: (QuietNavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = QLColors
    val elevation = if (c.isDark) 12.dp else 8.dp
    Surface(
        shape = CircleShape,
        color = c.navGlass,
        modifier = modifier
            .shadow(elevation, CircleShape, ambientColor = Color.Black.copy(alpha = 0.16f), spotColor = Color.Black.copy(alpha = 0.16f))
            .height(62.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QuietNavTab.entries.forEach { tab ->
                val active = tab == selected
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) c.inkBlueSoft else Color.Transparent)
                        .clickable { onSelect(tab) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        QuietTabIcon(tab = tab, tint = if (active) c.inkBlue else c.inkSecondary)
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) c.inkBlue else c.inkSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Quiet monochrome 18dp vector icons drawn with clean 1.8dp strokes. */
@Composable
fun QuietTabIcon(
    tab: QuietNavTab,
    tint: Color,
    modifier: Modifier = Modifier.size(18.dp),
) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        when (tab) {
            QuietNavTab.RECORDS -> {
                // Minimal ledger lines
                drawLine(tint, Offset(w * 0.15f, h * 0.25f), Offset(w * 0.85f, h * 0.25f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.15f, h * 0.52f), Offset(w * 0.72f, h * 0.52f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.15f, h * 0.78f), Offset(w * 0.55f, h * 0.78f), stroke.width, StrokeCap.Round)
            }
            QuietNavTab.CURVE -> {
                // Smooth PK curve
                val path = Path().apply {
                    moveTo(w * 0.10f, h * 0.80f)
                    cubicTo(w * 0.28f, h * 0.10f, w * 0.50f, h * 0.15f, w * 0.90f, h * 0.74f)
                }
                drawPath(path, tint, style = stroke)
            }
            QuietNavTab.LIBRARY -> {
                // Capsule outline
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.15f, h * 0.28f),
                    size = Size(w * 0.70f, h * 0.44f),
                    cornerRadius = CornerRadius(h * 0.22f, h * 0.22f),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.50f, h * 0.28f), Offset(w * 0.50f, h * 0.72f), stroke.width)
            }
            QuietNavTab.REPORTS -> {
                // Document outline
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.20f, h * 0.12f),
                    size = Size(w * 0.60f, h * 0.76f),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.34f, h * 0.40f), Offset(w * 0.66f, h * 0.40f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, h * 0.60f), Offset(w * 0.56f, h * 0.60f), stroke.width, StrokeCap.Round)
            }
            QuietNavTab.DATA -> {
                // Stacked database layers
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.18f),
                    size = Size(w * 0.68f, h * 0.26f),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = stroke,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.56f),
                    size = Size(w * 0.68f, h * 0.26f),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = stroke,
                )
            }
        }
    }
}
