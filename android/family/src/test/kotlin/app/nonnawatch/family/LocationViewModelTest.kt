package app.nonnawatch.family

import app.nonnawatch.family.data.DataProblem
import app.nonnawatch.family.data.Home
import app.nonnawatch.family.data.HomeLocation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocationViewModelTest {
    private val repository = FakeRepository()
    private val rome = HomeLocation(41.9028, 12.4964)
    private val sharp = LocationFix(rome, accuracyMeters = 12f)

    private fun home(location: HomeLocation? = null) =
        Home("maria", "Maria", "Europe/Rome", listOf("it"), emptyMap(), emptyList(), location = location)

    private fun TestScope.viewModel(locator: HomeLocator, home: Home = home()): LocationViewModel {
        val viewModel = LocationViewModel("maria", repository, locator)
        repository.homeDoc.tryEmit(home)
        runCurrent()
        return viewModel
    }

    @Before
    fun useTestMainThread() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun restoreMainThread() {
        Dispatchers.resetMain()
    }

    @Test
    fun savesWhereThePhoneIs() = runTest {
        val viewModel = viewModel(locator = { sharp })

        viewModel.saveHere()

        assertEquals(listOf(rome), repository.savedLocations)
        assertFalse(viewModel.saving)
        assertEquals("Saved. Every alert now has a Directions button to this place.", viewModel.notice)
    }

    @Test
    fun noPositionFoundSavesNothing() = runTest {
        val viewModel = viewModel(locator = { null })

        viewModel.saveHere()

        assertEquals(emptyList<HomeLocation>(), repository.savedLocations)
        assertTrue(viewModel.notice!!.startsWith("No location found."))
    }

    @Test
    fun aRoughPositionIsNotSaved() = runTest {
        // What Android gives with only the approximate permission: blurred to about 2 km.
        val viewModel = viewModel(locator = { LocationFix(rome, accuracyMeters = 2000f) })

        viewModel.saveHere()

        assertEquals(emptyList<HomeLocation>(), repository.savedLocations)
        assertTrue(viewModel.notice!!.startsWith("Not saved: this position could be 2000 m off"))
        assertFalse(viewModel.saving)
    }

    @Test
    fun aPositionJustWithinTheLimitIsSaved() = runTest {
        val viewModel = viewModel(locator = { LocationFix(rome, LocationViewModel.MAX_ERROR_METERS) })

        viewModel.saveHere()

        assertEquals(listOf(rome), repository.savedLocations)
    }

    @Test
    fun locationNotAllowedIsShownNotThrown() = runTest {
        val viewModel = viewModel(locator = { throw SecurityException("permission revoked") })

        viewModel.saveHere()

        assertEquals("Not saved: permission revoked", viewModel.notice)
        assertFalse(viewModel.saving)
    }

    @Test
    fun aFailedSaveSaysWhy() = runTest {
        repository.locationProblem = DataProblem("you are offline")
        val viewModel = viewModel(locator = { sharp })

        viewModel.saveHere()

        assertEquals("Not saved: you are offline", viewModel.notice)
        assertFalse(viewModel.saving)
    }

    @Test
    fun aSecondTapWhileFindingIsIgnored() = runTest {
        val found = CompletableDeferred<LocationFix?>()
        var asked = 0
        val viewModel = viewModel(locator = { asked += 1; found.await() })

        viewModel.saveHere()
        viewModel.saveHere()
        assertTrue(viewModel.saving)

        found.complete(sharp)
        runCurrent()

        assertEquals(1, asked)
        assertEquals(listOf(rome), repository.savedLocations)
    }

    @Test
    fun showsTheLocationSavedInTheHome() = runTest {
        val viewModel = viewModel(locator = { null }, home = home(location = rome))

        assertEquals(rome, viewModel.saved)
    }

    @Test
    fun deniedSaysWhereToAllowIt() = runTest {
        val viewModel = viewModel(locator = { sharp })
        assertNull(viewModel.notice)

        viewModel.locationDenied()

        assertTrue(viewModel.notice!!.contains("Settings → Apps → Nonna Family → Permissions"))
        assertEquals(emptyList<HomeLocation>(), repository.savedLocations)
    }
}
