package com.manhwarec.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manhwarec.app.R

/*
 * The v2 building blocks (Figma "v2 · Components" sheet). Pieces that look smaller than 48 dp (36 dp
 * chips, 40 dp buttons) still get a 48 dp tap area from Material's minimumInteractiveComponentSize.
 */

private val Pill = CircleShape
val CardShape = RoundedCornerShape(20.dp)

/** A drawable from res/drawable as an icon, tinted with the current content colour unless [tint] is given. */
@Composable
fun AppIcon(@DrawableRes id: Int, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color? = null) {
    if (tint != null) Icon(painterResource(id), contentDescription, modifier.size(size), tint = tint)
    else Icon(painterResource(id), contentDescription, modifier.size(size))
}

/** The main action: a filled terracotta pill, 48 dp high. */
@Composable
fun PrimaryButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null, enabled: Boolean = true, height: Dp = 48.dp,
) {
    Button(
        onClick = onClick, enabled = enabled, shape = Pill,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = height),
    ) { ButtonContent(text, icon) }
}

/** A quieter action on the surface-high colour (Add, Refresh data now, Not interested on Detail). */
@Composable
fun TonalButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null, enabled: Boolean = true, height: Dp = 40.dp,
) {
    FilledTonalButton(
        onClick = onClick, enabled = enabled, shape = Pill,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = height),
    ) { ButtonContent(text, icon) }
}

/** An outlined pill in the ink colour ("Open on AniList"). */
@Composable
fun OutlinedPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = Pill,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = 48.dp),
    ) { ButtonContent(text, icon) }
}

/** A text-only action in terracotta ("Clear", "Edit", "Skip for now"). */
@Composable
fun AppTextButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null, enabled: Boolean = true, color: Color = MaterialTheme.colorScheme.primary,
    @DrawableRes trailingIcon: Int? = null,
) {
    TextButton(
        onClick = onClick, enabled = enabled, shape = Pill,
        colors = ButtonDefaults.textButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = 40.dp),
    ) {
        if (trailingIcon == null) ButtonContent(text, icon)
        else {
            Text(text, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(2.dp))
            AppIcon(trailingIcon, null, size = 18.dp)
        }
    }
}

@Composable
private fun RowScope.ButtonContent(text: String, @DrawableRes icon: Int?) {
    if (icon != null) {
        AppIcon(icon, null, size = 20.dp)
        Spacer(Modifier.width(8.dp))
    }
    Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
}

/** A round 48 dp icon button, optionally on a filled circle (on covers). */
@Composable
fun RoundIconButton(
    @DrawableRes icon: Int, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    container: Color = Color.Transparent, tint: Color = MaterialTheme.colorScheme.onSurface, iconSize: Dp = 24.dp, size: Dp = 48.dp,
) {
    IconButton(
        onClick = onClick, modifier = modifier.size(size),
        colors = IconButtonDefaults.iconButtonColors(containerColor = container, contentColor = tint),
    ) { AppIcon(icon, contentDescription, size = iconSize) }
}

/**
 * A 36 dp pill chip. Selected: terracotta with a tick. [extra] is a smaller second label (a genre's
 * share, "38%"); [trailingIcon] replaces the tick (the length chip's ▾); [leading] goes before the
 * label (a status dot), and gets whether the chip is selected.
 */
@Composable
fun PillChip(
    label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    extra: String? = null, showCheck: Boolean = true, @DrawableRes trailingIcon: Int? = null,
    leading: (@Composable (selected: Boolean) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, shape = Pill, modifier = modifier,
        color = if (selected) colors.primary else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onPrimary else colors.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (extra != null) 6.dp else 4.dp),
        ) {
            if (selected && showCheck && trailingIcon == null) AppIcon(R.drawable.ic_check, null, size = 16.dp)
            else if (leading != null) Box(Modifier.padding(end = 2.dp)) { leading(selected) }
            Text(label, style = MaterialTheme.typography.labelMedium)
            if (extra != null) Text(
                extra, style = MaterialTheme.typography.bodySmall,
                color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            )
            if (trailingIcon != null) AppIcon(trailingIcon, null, size = 18.dp)
        }
    }
}

/**
 * Two or three choices on a surface-high track; the chosen one is a terracotta pill. Each choice is
 * 48 dp tall to tap, though the track looks 40 dp.
 */
@Composable
fun SegmentedPills(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val track = colors.surfaceContainerHigh
    Row(
        modifier
            .heightIn(min = 48.dp)
            .drawBehind {
                val inset = 4.dp.toPx()
                val h = size.height - 2 * inset
                drawRoundRect(track, Offset(0f, inset), Size(size.width, h), CornerRadius(h / 2, h / 2))
            }
            .padding(horizontal = 4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                    .selectable(selected = on, onClick = { onSelect(i) }, role = Role.RadioButton),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 32.dp)
                        .background(if (on) colors.primary else Color.Transparent, Pill)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                        color = if (on) colors.onPrimary else colors.onSurface,
                    )
                }
            }
        }
    }
}

/**
 * A top-level screen's title (For You, Library…): 32 sp, an optional caption, and actions on the right.
 * The screen keeps it below the status bar (its Scaffold uses the status-bar insets).
 */
@Composable
fun ScreenHeader(
    title: String, modifier: Modifier = Modifier, subtitle: String? = null,
    bottom: Dp = 4.dp, actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = bottom),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

/** A pushed screen's bar: back, a 20 sp title, and optional text or actions on the right. */
@Composable
fun AppTopBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RoundIconButton(R.drawable.ic_back, "Back", onBack)
        Text(
            title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/** A 20 sp section title ("More for you", "The numbers"). */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = modifier)
}

/** A v2 card: the surface colour, 20 dp corners, no shadow. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surface, shape: Shape = CardShape,
    padding: PaddingValues = PaddingValues(16.dp), spacing: Dp = 8.dp, onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val inner: @Composable () -> Unit = {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
    if (onClick != null) Surface(onClick = onClick, modifier = modifier, shape = shape, color = color, content = inner)
    else Surface(modifier = modifier, shape = shape, color = color, content = inner)
}

/** "Why" lines: a sparkle and the reason, as on the hero and the grid tiles. */
@Composable
fun ReasonLine(
    text: String, modifier: Modifier = Modifier, iconSize: Dp = 16.dp, iconTint: Color = MaterialTheme.colorScheme.tertiary,
    style: TextStyle = MaterialTheme.typography.bodySmall, color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines: Int = Int.MAX_VALUE, gap: Dp = 6.dp,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap)) {
        AppIcon(R.drawable.ic_sparkle, null, size = iconSize, tint = iconTint, modifier = Modifier.padding(top = 1.dp))
        Text(text, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

/** A recommender reason as shown to people: "A -> B" becomes "A → B". */
fun prettyReason(reason: String): String = reason.replace(" -> ", " → ")

/** The snackbar in v2 colours: ink background, 14 dp corners, "Undo" in the wash colour. */
@Composable
fun AppSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { data ->
        Snackbar(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(14.dp),
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            action = data.visuals.actionLabel?.let { label ->
                {
                    TextButton(onClick = { data.performAction() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.extended.snackbarAction)) {
                        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold))
                    }
                }
            },
        ) { Text(data.visuals.message, style = MaterialTheme.typography.labelMedium) }
    }
}
