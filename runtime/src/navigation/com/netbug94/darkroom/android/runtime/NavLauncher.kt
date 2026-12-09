package com.netbug94.darkroom.android.runtime

import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavGraph
import androidx.navigation.NavGraphNavigator
import androidx.navigation.fragment.DialogFragmentNavigator
import androidx.navigation.fragment.FragmentNavigator
import androidx.navigation.fragment.NavHostFragment

/**
 * Opens a Fragment as the only destination of a small navigation graph, inside a NavHostFragment, so
 * `findNavController()` and `navArgs()` work like in the app. The app's own graphs aren't loaded: they may use
 * custom destination types, and the screens before this one would run too.
 */
class NavLauncher : FragmentNavLauncher {
    override fun launch(activity: FragmentActivity, case: FragmentCase, arguments: Bundle) {
        val destination = checkNotNull(case.destination)
        val host = NavHostFragment()
        activity.supportFragmentManager.beginTransaction()
            .add(android.R.id.content, host)
            .setPrimaryNavigationFragment(host)
            .commitNow()

        val controller = host.navController
        val navigators = controller.navigatorProvider
        val id = activity.resources.getIdentifier(destination.idName, "id", activity.packageName)
            .takeIf { it != 0 } ?: View.generateViewId()
        val node = if (destination.isDialog) {
            DialogFragmentNavigator.Destination(navigators.getNavigator(DialogFragmentNavigator::class.java))
                .apply { setClassName(case.className) }
        } else {
            FragmentNavigator.Destination(navigators.getNavigator(FragmentNavigator::class.java))
                .apply { setClassName(case.className) }
        }
        node.id = id
        val graph = NavGraph(navigators.getNavigator(NavGraphNavigator::class.java))
        graph.addDestination(node)
        graph.setStartDestination(id)
        controller.setGraph(graph, arguments)
    }
}
