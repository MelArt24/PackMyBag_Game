package com.am24.packmybag.navigation

import androidx.compose.runtime.Composable
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import com.am24.packmybag.R

@Composable
fun BottomNavigationBar(
    currentDestination: NavDestination?,
    onNavigate: (Any) -> Unit
) {
    NavigationBar {
        NavigationBarItem(
            selected = currentDestination?.hasRoute<Main>() == true,
            onClick = { onNavigate(Main) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_home),
                    contentDescription = null
                )
            },
            label = {
                Text(
                    stringResource(R.string.navigation_main)
                )
            }
        )
        NavigationBarItem(
            selected = currentDestination?.hasRoute<Portfolio>() == true ||
                currentDestination?.hasRoute<TransactionHistory>() == true,
            onClick = { onNavigate(Portfolio) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_home), // not correct, but Home for now
                    contentDescription = null
                )
            },
            label = {
                Text(
                    stringResource(R.string.navigation_portfolio)
                )
            }
        )
        NavigationBarItem(
            selected = currentDestination?.hasRoute<Milestones>() == true,
            onClick = { onNavigate(Milestones) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_home), // not correct, but Home for now
                    contentDescription = null
                )
            },
            label = {
                Text(
                    stringResource(R.string.navigation_milestones)
                )
            }
        )
        NavigationBarItem(
            selected = currentDestination?.hasRoute<Profile>() == true,
            onClick = { onNavigate(Profile) },
            icon = {
                Icon(
                    painterResource(R.drawable.ic_home), // not correct, but Home for now
                    contentDescription = null
                )
            },
            label = {
                Text(
                    stringResource(R.string.navigation_profile)
                )
            }
        )
    }
}
