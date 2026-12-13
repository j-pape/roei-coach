package nl.roeicoach.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * Only for the CI screenshots on iOS (launch argument `-scrolly <px>`): the initial scroll position of the session report, to photograph the cards further down. Always 0 in a regular start
 * (nothing provides another value), so the screens behave as before.
 */
val LocalDebugInitialScroll = compositionLocalOf { 0 }
