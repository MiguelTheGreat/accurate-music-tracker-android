package com.musictracker.app.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import com.musictracker.app.di.AppContainer
import com.musictracker.app.ui.components.glass.LiquidGlassBackdropHost
import com.musictracker.app.ui.components.glass.LiquidGlassNavBar
import com.musictracker.app.ui.components.glass.LiquidGlassNavItem
import com.musictracker.app.ui.components.glass.ScrollEdgeContainer
import com.musictracker.app.ui.components.glass.rememberNavBarScrollConnection
import com.musictracker.app.ui.screens.home.HomeRoute
import com.musictracker.app.ui.screens.home.HomeViewModel
import com.musictracker.app.ui.screens.settings.SettingsRoute
import com.musictracker.app.ui.screens.settings.SettingsViewModel
import com.musictracker.app.ui.screens.stats.StatsRoute
import com.musictracker.app.ui.screens.stats.StatsViewModel
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.worker.WeeklyDigestWorker

private val TabSlideEasing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private const val TAB_SLIDE_DURATION_MS = 220

private fun directionalEnterTransition(
    fromRoute: String?,
    toRoute: String?,
    feel: com.musictracker.app.data.preferences.MotionFeel
): EnterTransition {
    if (feel == com.musictracker.app.data.preferences.MotionFeel.REDUCED) return EnterTransition.None
    val direction = tabTransitionDirection(fromRoute, toRoute)
    if (direction == 0) return EnterTransition.None
    return slideInHorizontally(
        animationSpec = tween(durationMillis = TAB_SLIDE_DURATION_MS, easing = TabSlideEasing),
        initialOffsetX = { fullWidth -> if (direction > 0) fullWidth else -fullWidth }
    )
}

private fun directionalExitTransition(
    fromRoute: String?,
    toRoute: String?,
    feel: com.musictracker.app.data.preferences.MotionFeel
): ExitTransition {
    if (feel == com.musictracker.app.data.preferences.MotionFeel.REDUCED) return ExitTransition.None
    val direction = tabTransitionDirection(fromRoute, toRoute)
    if (direction == 0) return ExitTransition.None
    return slideOutHorizontally(
        animationSpec = tween(durationMillis = TAB_SLIDE_DURATION_MS, easing = TabSlideEasing),
        targetOffsetX = { fullWidth -> if (direction > 0) -fullWidth else fullWidth }
    )
}

@Composable
fun MusicTrackerNavHost(
    appContainer: AppContainer,
    incomingBlendCode: String? = null,
    onConsumeIncomingBlendCode: () -> Unit = {},
    incomingSyncPayload: String? = null,
    onConsumeIncomingSyncPayload: () -> Unit = {},
    incomingOpenRoute: String? = null,
    onConsumeIncomingOpenRoute: () -> Unit = {},
    navController: NavHostController = rememberNavController(),
    modifier: Modifier = Modifier
) {
    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(appContainer))
    val statsViewModel: StatsViewModel = viewModel(factory = StatsViewModel.factory(appContainer))
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(appContainer))

    var pendingOpenDiscover by remember { mutableStateOf(false) }
    var pendingOpenCalendar by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(incomingBlendCode) {
        if (!incomingBlendCode.isNullOrBlank()) {
            navController.navigate(AppDestination.STATS.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(incomingSyncPayload) {
        if (!incomingSyncPayload.isNullOrBlank()) {
            navController.navigate(AppDestination.SETTINGS.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(incomingOpenRoute) {
        when (incomingOpenRoute) {
            WeeklyDigestWorker.ROUTE_STATS,
            com.musictracker.app.widget.CollectoWidgetRoutes.ROUTE_STATS -> {
                navController.navigate(AppDestination.STATS.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
                onConsumeIncomingOpenRoute()
            }

            com.musictracker.app.widget.CollectoWidgetRoutes.ROUTE_CALENDAR -> {
                pendingOpenCalendar = true
                navController.navigate(AppDestination.STATS.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
                onConsumeIncomingOpenRoute()
            }

            com.musictracker.app.widget.CollectoWidgetRoutes.ROUTE_DISCOVER -> {
                pendingOpenDiscover = true
                navController.navigate(AppDestination.HOME.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
                onConsumeIncomingOpenRoute()
            }

            com.musictracker.app.widget.CollectoWidgetRoutes.ROUTE_HOME -> {
                navController.navigate(AppDestination.HOME.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
                onConsumeIncomingOpenRoute()
            }
        }
    }

    MusicTrackerNavHost(
        navController = navController,
        homeContent = {
            HomeRoute(
                viewModel = homeViewModel,
                clock = appContainer.clock,
                systemPermissionHelper = appContainer.systemPermissionHelper,
                incomingOpenDiscover = pendingOpenDiscover,
                onConsumeIncomingOpenDiscover = { pendingOpenDiscover = false }
            )
        },
        statsContent = {
            StatsRoute(
                viewModel = statsViewModel,
                listeningRepository = appContainer.listeningRepository,
                incomingBlendCode = incomingBlendCode,
                onConsumeIncomingBlendCode = onConsumeIncomingBlendCode,
                incomingOpenCalendar = pendingOpenCalendar,
                onConsumeIncomingOpenCalendar = { pendingOpenCalendar = false },
                onOpenListeningLab = {
                    navController.navigate(ROUTE_LISTENING_LAB) {
                        launchSingleTop = true
                    }
                }
            )
        },
        settingsContent = {
            SettingsRoute(
                viewModel = settingsViewModel,
                systemPermissionHelper = appContainer.systemPermissionHelper,
                incomingSyncPayload = incomingSyncPayload,
                onConsumeIncomingSyncPayload = onConsumeIncomingSyncPayload,
                onOpenAppearanceStudio = {
                    navController.navigate(ROUTE_APPEARANCE_STUDIO) {
                        launchSingleTop = true
                    }
                }
            )
        },
        appearanceStudioContent = {
            val studioScope = androidx.compose.runtime.rememberCoroutineScope()
            com.musictracker.app.ui.screens.settings.AppearanceStudioScreen(
                config = LiquidGlassTheme.appearance,
                onUpdateConfig = { transform ->
                    studioScope.launch {
                        appContainer.appearancePreferencesStore.update(transform)
                        appContainer.widgetUpdater.requestUpdate()
                    }
                },
                onApplyPreset = { preset ->
                    studioScope.launch {
                        appContainer.appearancePreferencesStore.applyPreset(preset)
                        appContainer.widgetUpdater.requestUpdate()
                    }
                },
                onResetToDefaults = {
                    studioScope.launch {
                        appContainer.appearancePreferencesStore.resetToDefaults()
                        appContainer.widgetUpdater.requestUpdate()
                    }
                },
                onBack = { navController.popBackStack() }
            )
        },
        listeningLabContent = {
            com.musictracker.app.ui.screens.stats.ListeningLabRoute(
                viewModel = statsViewModel,
                onNavigateBack = { navController.popBackStack() }
            )
        },
        modifier = modifier
    )
}

private const val ROUTE_APPEARANCE_STUDIO = "appearance_studio"
private const val ROUTE_LISTENING_LAB = "listening_lab"

@Composable
fun MusicTrackerNavHost(
    homeContent: @Composable () -> Unit,
    statsContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit,
    appearanceStudioContent: @Composable () -> Unit = {},
    listeningLabContent: @Composable () -> Unit = {},
    navController: NavHostController = rememberNavController(),
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val motionFeel = com.musictracker.app.ui.theme.rememberEffectiveMotionFeel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.HOME.route

    var isNavBarMinimized by remember { mutableStateOf(false) }
    val navScrollConnection = rememberNavBarScrollConnection { minimized ->
        isNavBarMinimized = if (accessibility.reduceMotion) false else minimized
    }

    val navItems = remember {
        AppDestination.entries.map { dest ->
            LiquidGlassNavItem(
                id = dest.route,
                label = dest.label,
                icon = dest.icon,
                selectedIcon = dest.selectedIcon,
                testTag = dest.testTag
            )
        }
    }

    LiquidGlassBackdropHost(
        modifier = modifier.fillMaxSize(),
        backgroundKey = Triple(colors.contentBackground, colors.accentBlue, colors.isDark),
        background = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.contentBackground)
                    .drawWithCache {
                        if (accessibility.reduceTransparency || size.width < 1f || size.height < 1f) {
                            onDrawBehind {}
                        } else {
                            val isAmoled = colors.isDark &&
                                colors.contentBackground.red == 0f &&
                                colors.contentBackground.green == 0f &&
                                colors.contentBackground.blue == 0f
                            if (isAmoled) {
                                return@drawWithCache onDrawBehind {}
                            }
                            val primaryAlpha = if (colors.isDark) 0.26f else 0.20f
                            val secondaryAlpha = if (colors.isDark) 0.17f else 0.14f
                            val tertiaryAlpha = if (colors.isDark) 0.14f else 0.11f

                            val primaryColor = colors.accentBlue
                            val violetColor = lerp(colors.accentBlue, Color(0xFF8B5CF6), 0.55f)
                            val tealColor = lerp(colors.accentBlue, Color(0xFF14B8A6), 0.55f)
                            val maxDim = maxOf(size.width, size.height)

                            val primaryAura = Brush.radialGradient(
                                colors = listOf(primaryColor.copy(alpha = primaryAlpha), Color.Transparent),
                                center = Offset(size.width * 0.18f, size.height * 0.14f),
                                radius = maxDim * 0.62f
                            )
                            val violetAura = Brush.radialGradient(
                                colors = listOf(violetColor.copy(alpha = secondaryAlpha), Color.Transparent),
                                center = Offset(size.width * 0.88f, size.height * 0.44f),
                                radius = maxDim * 0.58f
                            )
                            val tealAura = Brush.radialGradient(
                                colors = listOf(tealColor.copy(alpha = tertiaryAlpha), Color.Transparent),
                                center = Offset(size.width * 0.22f, size.height * 0.84f),
                                radius = maxDim * 0.56f
                            )

                            onDrawBehind {
                                drawRect(brush = primaryAura)
                                drawRect(brush = violetAura)
                                drawRect(brush = tealAura)
                            }
                        }
                    }
            )
        },
        overlay = {
            androidx.compose.animation.AnimatedVisibility(
                visible = currentRoute != ROUTE_APPEARANCE_STUDIO && currentRoute != ROUTE_LISTENING_LAB,
                enter = if (accessibility.reduceMotion) {
                    EnterTransition.None
                } else {
                    androidx.compose.animation.fadeIn(
                        animationSpec = tween(durationMillis = 200)
                    ) + androidx.compose.animation.scaleIn(
                        initialScale = 0.92f,
                        animationSpec = com.musictracker.app.ui.theme.dropletSpring(motionFeel)
                    )
                },
                exit = if (accessibility.reduceMotion) {
                    ExitTransition.None
                } else {
                    androidx.compose.animation.fadeOut(
                        animationSpec = tween(durationMillis = 150)
                    ) + androidx.compose.animation.scaleOut(
                        targetScale = 0.92f,
                        animationSpec = tween(durationMillis = 150)
                    )
                }
            ) {
                ScrollEdgeContainer(modifier = Modifier.fillMaxSize()) {
                    val morphCoordinator = com.musictracker.app.ui.components.glass.LocalLiquidMorphCoordinator.current
                    val isNavMorphed = morphCoordinator?.isNavBarMorphed == true
                    val navBarHandoffAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isNavMorphed) 0f else 1f,
                        animationSpec = tween(durationMillis = if (isNavMorphed) 40 else 120),
                        label = "navbar_water_handoff_alpha"
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 12.dp)
                    ) {
                        LiquidGlassNavBar(
                            items = navItems,
                            selectedId = currentRoute,
                            onSelect = { targetRoute ->
                                isNavBarMinimized = false
                                if (targetRoute != currentRoute) {
                                    navController.navigate(targetRoute) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            isMinimized = isNavBarMinimized && !accessibility.reduceMotion,
                            modifier = Modifier
                                .testTag(TestTags.NAV_BAR)
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionOnScreen()
                                    val sz = coords.size
                                    if (sz.width > 0 && sz.height > 0) {
                                        morphCoordinator?.navBarBoundsInScreen =
                                            androidx.compose.ui.geometry.Rect(
                                                left = pos.x,
                                                top = pos.y,
                                                right = pos.x + sz.width,
                                                bottom = pos.y + sz.height
                                            )
                                    }
                                }
                                .graphicsLayer {
                                    alpha = navBarHandoffAlpha
                                }
                        )
                    }
                }
            }
        }
    ) {
        NavHost(
            navController = navController,
            startDestination = AppDestination.HOME.route,
            enterTransition = {
                directionalEnterTransition(
                    fromRoute = initialState.destination.route,
                    toRoute = targetState.destination.route,
                    feel = motionFeel
                )
            },
            exitTransition = {
                directionalExitTransition(
                    fromRoute = initialState.destination.route,
                    toRoute = targetState.destination.route,
                    feel = motionFeel
                )
            },
            popEnterTransition = {
                directionalEnterTransition(
                    fromRoute = initialState.destination.route,
                    toRoute = targetState.destination.route,
                    feel = motionFeel
                )
            },
            popExitTransition = {
                directionalExitTransition(
                    fromRoute = initialState.destination.route,
                    toRoute = targetState.destination.route,
                    feel = motionFeel
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(navScrollConnection)
        ) {
            composable(AppDestination.HOME.route) { homeContent() }
            composable(
                route = AppDestination.STATS.route,
                exitTransition = {
                    if (targetState.destination.route == ROUTE_LISTENING_LAB) {
                        if (accessibility.reduceMotion) {
                            ExitTransition.None
                        } else {
                            slideOutHorizontally(
                                animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                                targetOffsetX = { fullWidth -> -fullWidth / 8 }
                            ) + androidx.compose.animation.scaleOut(
                                targetScale = 0.96f,
                                animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                            ) + androidx.compose.animation.fadeOut(
                                animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                            )
                        }
                    } else {
                        directionalExitTransition(
                            fromRoute = initialState.destination.route,
                            toRoute = targetState.destination.route,
                            feel = motionFeel
                        )
                    }
                },
                popEnterTransition = {
                    if (initialState.destination.route == ROUTE_LISTENING_LAB) {
                        if (accessibility.reduceMotion) {
                            EnterTransition.None
                        } else {
                            slideInHorizontally(
                                animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                                initialOffsetX = { fullWidth -> -fullWidth / 8 }
                            ) + androidx.compose.animation.scaleIn(
                                initialScale = 0.96f,
                                animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                            ) + androidx.compose.animation.fadeIn(
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                            )
                        }
                    } else {
                        directionalEnterTransition(
                            fromRoute = initialState.destination.route,
                            toRoute = targetState.destination.route,
                            feel = motionFeel
                        )
                    }
                }
            ) { statsContent() }
            composable(
                route = AppDestination.SETTINGS.route,
                exitTransition = {
                    if (targetState.destination.route == ROUTE_APPEARANCE_STUDIO) {
                        if (accessibility.reduceMotion) {
                            ExitTransition.None
                        } else {
                            slideOutHorizontally(
                                animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                                targetOffsetX = { fullWidth -> -fullWidth / 8 }
                            ) + androidx.compose.animation.scaleOut(
                                targetScale = 0.96f,
                                animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                            ) + androidx.compose.animation.fadeOut(
                                animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                            )
                        }
                    } else {
                        directionalExitTransition(
                            fromRoute = initialState.destination.route,
                            toRoute = targetState.destination.route,
                            feel = motionFeel
                        )
                    }
                },
                popEnterTransition = {
                    if (initialState.destination.route == ROUTE_APPEARANCE_STUDIO) {
                        if (accessibility.reduceMotion) {
                            EnterTransition.None
                        } else {
                            slideInHorizontally(
                                animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                                initialOffsetX = { fullWidth -> -fullWidth / 8 }
                            ) + androidx.compose.animation.scaleIn(
                                initialScale = 0.96f,
                                animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                            ) + androidx.compose.animation.fadeIn(
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
                            )
                        }
                    } else {
                        directionalEnterTransition(
                            fromRoute = initialState.destination.route,
                            toRoute = targetState.destination.route,
                            feel = motionFeel
                        )
                    }
                }
            ) { settingsContent() }
            composable(
                route = ROUTE_APPEARANCE_STUDIO,
                enterTransition = {
                    if (accessibility.reduceMotion) {
                        EnterTransition.None
                    } else {
                        slideInHorizontally(
                            animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                            initialOffsetX = { fullWidth -> fullWidth / 5 }
                        ) + androidx.compose.animation.scaleIn(
                            initialScale = 0.95f,
                            animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                        ) + androidx.compose.animation.fadeIn(
                            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                        )
                    }
                },
                popExitTransition = {
                    if (accessibility.reduceMotion) {
                        ExitTransition.None
                    } else {
                        slideOutHorizontally(
                            animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                            targetOffsetX = { fullWidth -> fullWidth / 5 }
                        ) + androidx.compose.animation.scaleOut(
                            targetScale = 0.95f,
                            animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                        ) + androidx.compose.animation.fadeOut(
                            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                        )
                    }
                }
            ) {
                appearanceStudioContent()
            }
            composable(
                route = ROUTE_LISTENING_LAB,
                enterTransition = {
                    if (accessibility.reduceMotion) {
                        EnterTransition.None
                    } else {
                        slideInHorizontally(
                            animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                            initialOffsetX = { fullWidth -> fullWidth / 5 }
                        ) + androidx.compose.animation.scaleIn(
                            initialScale = 0.95f,
                            animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                        ) + androidx.compose.animation.fadeIn(
                            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                        )
                    }
                },
                popExitTransition = {
                    if (accessibility.reduceMotion) {
                        ExitTransition.None
                    } else {
                        slideOutHorizontally(
                            animationSpec = com.musictracker.app.ui.theme.tabMomentumSpring(motionFeel),
                            targetOffsetX = { fullWidth -> fullWidth / 5 }
                        ) + androidx.compose.animation.scaleOut(
                            targetScale = 0.95f,
                            animationSpec = com.musictracker.app.ui.theme.fluidContainerSpring(motionFeel)
                        ) + androidx.compose.animation.fadeOut(
                            animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing)
                        )
                    }
                }
            ) {
                listeningLabContent()
            }
        }
    }
}
