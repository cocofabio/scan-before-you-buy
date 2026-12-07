package com.scanbeforeyoubuy.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import com.scanbeforeyoubuy.domain.COINGECKO_ATTRIBUTION
import com.scanbeforeyoubuy.domain.COINGECKO_ATTRIBUTION_URL
import com.scanbeforeyoubuy.ui.theme.Muted

@Composable
internal fun CoinGeckoCredit(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Text(
        text = COINGECKO_ATTRIBUTION,
        modifier = modifier.clickable(role = Role.Button) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(COINGECKO_ATTRIBUTION_URL)))
            }
        },
        style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
        color = Muted,
    )
}
