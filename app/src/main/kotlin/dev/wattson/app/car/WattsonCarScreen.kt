package dev.wattson.app.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import dev.wattson.app.R
import dev.wattson.dashboard.CarCell
import dev.wattson.dashboard.CarCellSlot
import dev.wattson.dashboard.CarCellTint
import dev.wattson.dashboard.CarDashboard
import dev.wattson.state.DeviceFleetStateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class WattsonCarScreen(
    carContext: CarContext,
    private val stateStore: DeviceFleetStateStore,
) : Screen(carContext), DefaultLifecycleObserver {

    private var cells: List<CarCell> = CarDashboard.build(emptyMap(), System.currentTimeMillis())

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        // New readings re-template immediately...
        lifecycleScope.launch {
            stateStore.devices.collect { devices ->
                cells = CarDashboard.build(devices, System.currentTimeMillis())
                invalidate()
            }
        }
        // ...and a 1 s tick re-evaluates staleness even when a frozen device sends nothing.
        lifecycleScope.launch {
            while (isActive) {
                delay(1_000L)
                cells = CarDashboard.build(stateStore.devices.value, System.currentTimeMillis())
                invalidate()
            }
        }
    }

    override fun onGetTemplate(): Template {
        val itemList = ItemList.Builder()
        cells.forEach { cell -> itemList.addItem(buildGridItem(cell)) }
        val header = Header.Builder()
            .setTitle("Wattson")
            .setStartHeaderAction(Action.APP_ICON)
            .build()
        return GridTemplate.Builder()
            .setHeader(header)
            .setSingleList(itemList.build())
            .build()
    }

    private fun buildGridItem(cell: CarCell): GridItem {
        val secondary = if (cell.isStale) "${cell.secondary} - stale" else cell.secondary
        val icon = CarIcon.Builder(IconCompat.createWithResource(carContext, iconRes(cell.slot)))
            .setTint(tintColor(cell.tint))
            .build()
        return GridItem.Builder()
            .setImage(icon, GridItem.IMAGE_TYPE_ICON)
            .setTitle(cell.primary)
            .setText(secondary)
            .build()
    }

    private fun iconRes(slot: CarCellSlot): Int = when (slot) {
        CarCellSlot.BATTERY -> R.drawable.ic_car_battery
        CarCellSlot.ALTERNATOR_STATE -> R.drawable.ic_car_alternator
        CarCellSlot.NET_FLOW -> R.drawable.ic_car_netflow
        CarCellSlot.TIME_REMAINING -> R.drawable.ic_car_time
        CarCellSlot.CAR_BATTERY -> R.drawable.ic_car_voltage
    }

    // The host has final say on color; these are honored only where the OEM theme allows.
    private fun tintColor(tint: CarCellTint): CarColor = when (tint) {
        CarCellTint.POSITIVE, CarCellTint.CHARGING -> CarColor.GREEN
        CarCellTint.NEGATIVE -> CarColor.RED
        CarCellTint.NEUTRAL, CarCellTint.MUTED -> CarColor.DEFAULT
    }
}
