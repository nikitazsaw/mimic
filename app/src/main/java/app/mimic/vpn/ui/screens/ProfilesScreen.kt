package app.mimic.vpn.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mimic.vpn.R
import app.mimic.vpn.ui.MimicUiState
import app.mimic.vpn.ui.components.MimicButton
import app.mimic.vpn.ui.components.MimicButtonStyle
import app.mimic.vpn.ui.components.MimicIcons
import app.mimic.vpn.ui.components.MimicIconButton
import app.mimic.vpn.ui.components.MimicSearchField
import app.mimic.vpn.ui.components.OctoCircle
import app.mimic.vpn.ui.components.ProfileRow
import app.mimic.vpn.ui.components.boldBody
import app.mimic.vpn.ui.components.dashedBorder
import app.mimic.vpn.ui.components.softShadow
import app.mimic.vpn.ui.data.ProfileConfig
import app.mimic.vpn.ui.model.ui
import app.mimic.vpn.ui.theme.MimicText
import app.mimic.vpn.ui.theme.mimicColors

@Composable
fun ProfilesScreen(
    uiState: MimicUiState,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onAddProfile: () -> Unit,
    onActivate: (String) -> Unit,
    onOpenSheet: (String) -> Unit,
) {
    val c = mimicColors()
    val query = uiState.profileQuery.trim()
    val total = uiState.profiles.size
    val linkNote = stringResource(R.string.profile_link_note)
    val filtered = if (query.isEmpty()) {
        uiState.profiles
    } else {
        uiState.profiles.filter { profile ->
            val info = profile.protocol.ui()
            val details = ProfileConfig.decode(profile, linkNote, linkNote)
            val haystack = listOf(
                profile.name,
                details.host,
                stringResource(info.labelRes),
                stringResource(info.tagRes),
                details.note,
            ).joinToString(" ").lowercase()
            haystack.contains(query.lowercase())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(bottom = 14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.profiles_title),
                style = MimicText.h1,
                color = c.text,
                modifier = Modifier.weight(1f),
            )
            MimicIconButton(
                icon = MimicIcons.Plus,
                contentDescription = stringResource(R.string.profiles_add_cd),
                onClick = onAddProfile,
                size = 44.dp,
                radius = 16.dp,
                lime = true,
                iconSize = 21.dp,
            )
        }

        MimicSearchField(
            value = uiState.profileQuery,
            onValueChange = onQueryChange,
            placeholder = stringResource(R.string.profiles_search_hint),
            clearContentDescription = stringResource(R.string.profiles_search_clear_cd),
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(10.dp))

        if (total == 0) {
            EmptyProfilesCard(onAddProfile = onAddProfile)
        } else {
            val summary: AnnotatedString = if (query.isNotEmpty()) {
                val foundText = stringResource(R.string.profiles_found, filtered.size, total)
                val number = filtered.size.toString()
                buildAnnotatedString {
                    val index = foundText.indexOf(number)
                    if (index >= 0) {
                        withStyle(SpanStyle(color = c.faint)) { append(foundText.substring(0, index)) }
                        withStyle(SpanStyle(color = c.muted, fontWeight = FontWeight.SemiBold)) {
                            append(number)
                        }
                        withStyle(SpanStyle(color = c.faint)) {
                            append(foundText.substring(index + number.length))
                        }
                    } else {
                        withStyle(SpanStyle(color = c.faint)) { append(foundText) }
                    }
                }
            } else {
                val quantity = pluralStringResource(R.plurals.profiles_count, total, total)
                val prefix = stringResource(R.string.profiles_summary_active, quantity)
                val activeName = uiState.activeProfile?.name ?: "—"
                boldBody(prefix, activeName, c.muted, c.faint)
            }
            Text(
                text = summary,
                style = MimicText.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                color = c.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 10.dp),
            )

            if (filtered.isEmpty()) {
                EmptySearchCard(query = query, onReset = onClearQuery)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    filtered.forEach { profile ->
                        key(profile.id) {
                            ProfileRow(
                                profile = profile,
                                active = profile.id == uiState.activeProfile?.id,
                                onActivate = { onActivate(profile.id) },
                                onMore = { onOpenSheet(profile.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyProfilesCard(onAddProfile: () -> Unit) {
    val c = mimicColors()
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp)
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .background(c.surface)
            .dashedBorder(c.line2, 1.dp, shape)
            .padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OctoCircle(
            size = 96.dp,
            background = c.surface2,
            markColor = c.octoIdle,
            eyeColor = c.surface2,
            border = c.line,
            markFraction = 0.58f,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.profiles_empty_title),
            style = MimicText.emptyTitle,
            color = c.text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.profiles_empty_text),
            style = MimicText.bodyMedium,
            color = c.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 250.dp),
        )
        Spacer(Modifier.height(16.dp))
        MimicButton(
            text = stringResource(R.string.home_add_profile),
            onClick = onAddProfile,
            style = MimicButtonStyle.Lime,
            leadingIcon = MimicIcons.Plus,
            leadingIconSize = 18.dp,
        )
    }
}

@Composable
private fun EmptySearchCard(query: String, onReset: () -> Unit) {
    val c = mimicColors()
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp)
            .softShadow(c, shape, 12.dp)
            .clip(shape)
            .background(c.surface)
            .dashedBorder(c.line2, 1.dp, shape)
            .padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(c.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = MimicIcons.Search,
                contentDescription = null,
                tint = c.octoIdle,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.profiles_search_empty_title),
            style = MimicText.emptyTitle,
            color = c.text,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.profiles_search_empty_text, query),
            style = MimicText.bodyMedium,
            color = c.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 250.dp),
        )
        Spacer(Modifier.height(16.dp))
        MimicButton(
            text = stringResource(R.string.profiles_reset_search),
            onClick = onReset,
            style = MimicButtonStyle.Soft,
        )
    }
}
