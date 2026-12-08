package com.example.bookdiarymobile.ui

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import com.example.bookdiarymobile.R
import com.example.bookdiarymobile.data.BookStatus
import com.example.bookdiarymobile.databinding.ActivityMainBinding
import dagger.hilt.android.AndroidEntryPoint

/**
 * Головна і єдина Activity у додатку.
 *
 * Виступає контейнером для `NavHostFragment` та керує `Toolbar`, `BottomNavigationView`,
 * `FloatingActionButton` і системними відступами (edge-to-edge / IME).
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    private lateinit var appBarConfiguration: AppBarConfiguration
    private var toolbarTitleTextView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()

        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        toolbarTitleTextView = binding.toolbar.findViewById(R.id.toolbar_title_text)

        val toolbarInitialTop = binding.toolbar.paddingTop
        val toolbarInitialLeft = binding.toolbar.paddingLeft
        val toolbarInitialRight = binding.toolbar.paddingRight
        val bottomNavInitialBottom = binding.bottomNavView.paddingBottom
        val bottomNavInitialLeft = binding.bottomNavView.paddingLeft
        val bottomNavInitialRight = binding.bottomNavView.paddingRight

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())

            binding.toolbar.updatePadding(
                top = toolbarInitialTop + systemBars.top,
                left = toolbarInitialLeft + systemBars.left,
                right = toolbarInitialRight + systemBars.right
            )
            binding.bottomNavView.updatePadding(
                bottom = bottomNavInitialBottom + systemBars.bottom,
                left = bottomNavInitialLeft + systemBars.left,
                right = bottomNavInitialRight + systemBars.right
            )
            binding.navHostFragment.updatePadding(
                left = systemBars.left,
                right = systemBars.right,
                bottom = if (binding.bottomNavView.isVisible) 0 else maxOf(systemBars.bottom, ime.bottom)
            )
            WindowInsetsCompat.CONSUMED
        }

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController

        appBarConfiguration = AppBarConfiguration(
            setOf(
                R.id.readFragment, R.id.favoritesFragment, R.id.toReadFragment,
                R.id.backupFragment, R.id.statsFragment
            )
        )
        setupActionBarWithNavController(navController, appBarConfiguration)
        binding.bottomNavView.setupWithNavController(navController)

        binding.fabAdd.setOnClickListener {
            when (navController.currentDestination?.id) {
                R.id.readFragment -> {
                    val action = ReadFragmentDirections.actionReadFragmentToAddEditBookFragment(
                        bookStatus = BookStatus.READ.name
                    )
                    navController.navigate(action)
                }
                R.id.toReadFragment -> {
                    val action = ToReadFragmentDirections.actionToReadFragmentToAddEditBookFragment(
                        bookStatus = BookStatus.TO_READ.name
                    )
                    navController.navigate(action)
                }
            }
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            val isTopLevelDestination = appBarConfiguration.topLevelDestinations.contains(destination.id)
            binding.bottomNavView.isVisible = isTopLevelDestination
            ViewCompat.requestApplyInsets(binding.main)

            binding.fabAdd.visibility = when (destination.id) {
                R.id.readFragment, R.id.toReadFragment -> View.VISIBLE
                else -> View.GONE
            }

            if (destination.id != R.id.bookDetailFragment) {
                setToolbarTitle(getString(R.string.book_diary))
            }
        }
    }

    fun setToolbarTitle(title: String) {
        toolbarTitleTextView?.text = title
    }

    override fun onSupportNavigateUp(): Boolean {
        return navController.navigateUp() || super.onSupportNavigateUp()
    }
}
