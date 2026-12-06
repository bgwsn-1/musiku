// Apple iOS / Apple Music page shell for Audio Lab: Tok.Window canvas, collapsing Large Title,
// frosted top bar with circular glass Back button, and clean inset-grouped cards.

package app.musiku.ui.screens.audiolab

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musiku.LocalPlayerAwareWindowInsets
import app.musiku.R
import app.musiku.ui.component.LocalSettingsScroll
import app.musiku.ui.component.SettingsScroll
import app.musiku.ui.theme.SfPro
import app.musiku.ui.theme.Tok
import app.musiku.ui.theme.glassEdgeBrush
import app.musiku.ui.utils.stableStatusBars

private val ContentMaxWidth = 680.dp
private val SideMargin = 16.dp
private val BackSize = 36.dp

class LabTitle(
    val first: String,
    val second: String,
    val firstSize: TextUnit = 34.sp,
    val secondSize: TextUnit = 34.sp,
    val firstDim: Boolean = false,
    val secondDim: Boolean = false,
    val secondBadge: String? = null,
) {
    val combined: String
        get() = if (second.isBlank()) first else "$first $second"
}

@Composable
fun AudioLabPage(
    title: LabTitle,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    art: (@Composable BoxScope.(hidden: State<Boolean>) -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val statusTop = WindowInsets.stableStatusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val collapsePx = with(density) { 52.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Tok.Window),
    ) {
        val wide = maxWidth > ContentMaxWidth + SideMargin * 2
        val inset = if (wide) (maxWidth - ContentMaxWidth) / 2 + SideMargin else SideMargin
        val settingsScroll = remember(scroll, statusTop) { SettingsScroll(scroll, statusTop + 64.dp) }

        CompositionLocalProvider(LocalSettingsScroll provides settingsScroll) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Authentic iOS Large Title header
                Column(
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxWidth()
                        .padding(
                            start = SideMargin + 4.dp,
                            end = SideMargin + 4.dp,
                            top = statusTop + 58.dp,
                            bottom = 16.dp,
                        )
                        .graphicsLayer {
                            val t = (scroll.value / collapsePx).coerceIn(0f, 1f)
                            alpha = 1f - t * 0.9f
                            translationY = -t * 8f
                        },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = title.combined,
                            fontFamily = SfPro,
                            fontWeight = FontWeight.Bold,
                            fontSize = 34.sp,
                            lineHeight = 40.sp,
                            letterSpacing = (-0.5).sp,
                            color = Tok.Label1,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        title.secondBadge?.let { badge -> LabBadge(badge) }
                    }
                    if (subtitle != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            fontFamily = SfPro,
                            fontWeight = FontWeight.Normal,
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            color = Tok.Label3,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Body content
                Column(
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxWidth()
                        .padding(horizontal = SideMargin)
                        .padding(bottom = bottomInset + 36.dp),
                    content = content,
                )
            }
        }

        // Pinned collapsing Apple glass navigation bar
        PinnedTopBar(
            title = title.combined,
            scroll = scroll,
            statusTop = statusTop,
            inset = inset,
            collapsePx = collapsePx,
            onBack = onBack,
        )
    }
}

internal val LabArtOverhang = 0.dp

@Composable
private fun PinnedTopBar(
    title: String,
    scroll: ScrollState,
    statusTop: Dp,
    inset: Dp,
    collapsePx: Float,
    onBack: () -> Unit,
) {
    val barHeight = statusTop + 52.dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(barHeight),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = ((scroll.value - collapsePx * 0.35f) / (collapsePx * 0.65f)).coerceIn(0f, 1f)
                }
                .background(
                    Brush.verticalGradient(
                        listOf(Tok.Window.copy(alpha = 0.96f), Tok.Window.copy(alpha = 0.88f)),
                    ),
                ),
        ) {
            HorizontalDivider(
                thickness = 0.33.dp,
                color = Tok.Hairline,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
            Text(
                text = title,
                fontFamily = SfPro,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = Tok.Label1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 72.dp, vertical = 14.dp),
            )
        }

        LabBackButton(
            onBack = onBack,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = inset, bottom = 8.dp),
        )
    }
}

@Composable
fun LabSheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontFamily = SfPro,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.08).sp,
        color = Tok.Label3,
        modifier = modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 8.dp),
    )
}

@Composable
fun LabGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Tok.Surface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun LabBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Tok.AccentFill)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            fontFamily = SfPro,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = Tok.Accent,
            maxLines = 1,
        )
    }
}

@Composable
internal fun LabBackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(BackSize)
            .clip(CircleShape)
            .background(Tok.GlassFillStrong)
            .border(0.5.dp, glassEdgeBrush(), CircleShape)
            .clickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.arrow_back_ios),
            contentDescription = stringResource(R.string.lab_back),
            tint = Tok.Label1,
            modifier = Modifier.size(16.dp),
        )
    }
}
