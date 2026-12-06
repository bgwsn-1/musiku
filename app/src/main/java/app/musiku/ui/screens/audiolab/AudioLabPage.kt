// Musiku Studio Deck page shell: obsidian chassis, machined inline header bar, and engraved rack groups.

package app.musiku.ui.screens.audiolab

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musiku.LocalPlayerAwareWindowInsets
import app.musiku.R
import app.musiku.ui.component.LocalSettingsScroll
import app.musiku.ui.component.SettingsScroll
import app.musiku.ui.theme.SfPro
import app.musiku.ui.utils.stableStatusBars

private val ContentMaxWidth = 680.dp
private val SideMargin = 16.dp
private val BackSize = 36.dp

class LabTitle(
    val first: String,
    val second: String,
    val firstSize: TextUnit = 26.sp,
    val secondSize: TextUnit = 26.sp,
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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(LabColors.Chassis),
    ) {
        val settingsScroll = remember(scroll, statusTop) { SettingsScroll(scroll, statusTop + 68.dp) }

        CompositionLocalProvider(LocalSettingsScroll provides settingsScroll) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Machined studio console top bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LabColors.Card.copy(alpha = 0.92f))
                        .padding(top = statusTop),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = SideMargin, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LabBackButton(onBack = onBack)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = title.combined,
                                    fontFamily = SfPro,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    letterSpacing = (-0.3).sp,
                                    color = LabColors.Primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                title.secondBadge?.let { badge -> LabBadge(badge) }
                            }
                            if (subtitle != null) {
                                Text(
                                    text = subtitle,
                                    fontFamily = SfPro,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp,
                                    color = LabColors.Secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 1.dp, color = LabColors.Edge)
                }

                // Scrollable rack content
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxWidth()
                            .padding(horizontal = SideMargin)
                            .padding(top = 16.dp, bottom = bottomInset + 36.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

internal val LabArtOverhang = 0.dp

@Composable
fun LabSheetTitle(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(LabColors.Signal),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontFamily = SfPro,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = LabColors.Ink,
        )
        Spacer(Modifier.width(12.dp))
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = LabColors.Edge.copy(alpha = 0.7f),
        )
    }
}

@Composable
fun LabGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LabColors.Card)
            .border(1.dp, LabColors.Edge, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun LabBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(LabColors.SignalFill)
            .border(1.dp, LabColors.Signal.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            color = LabColors.Signal,
            maxLines = 1,
        )
    }
}

@Composable
internal fun LabBackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(BackSize)
            .clip(RoundedCornerShape(8.dp))
            .background(LabColors.Panel)
            .border(1.dp, LabColors.Edge, RoundedCornerShape(8.dp))
            .clickable(onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.arrow_back_ios),
            contentDescription = stringResource(R.string.lab_back),
            tint = LabColors.Primary,
            modifier = Modifier.size(15.dp),
        )
    }
}
