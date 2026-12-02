package com.argental.finance.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier
) {
    val zeroFormatted = MoneyFormatter.format(Money.ZERO)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        Text(
            text = "Overview",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        SectionCard(title = "Safe Daily Spend") {
            Text(
                text = zeroFormatted,
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Available once budget profile and accounts are configured.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
        ) {
            SectionCard(
                modifier = Modifier.weight(1f),
                title = "Net Worth"
            ) {
                Text(
                    text = zeroFormatted,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            SectionCard(
                modifier = Modifier.weight(1f),
                title = "Liquid Cash"
            ) {
                Text(
                    text = zeroFormatted,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        SectionCard(title = "Latest Transactions") {
            Text(
                text = "No transactions recorded yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
