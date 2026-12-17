package com.jiim.mahmoodms.throughput

import java.util.UUID

/**
 * Created by mahmoodms on 6/30/2016.
 * Constants
 */
// To prevent someone from accidentally instantiating the AppConstant class,
// give it an empty constructor.
class DataLiterals {
    companion object {
        // For Main Control
        internal val SERVICE_CONTROL = UUID.fromString("228bc000-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_CONTROL_COMMAND = UUID.fromString("228bc001-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_CONTROL_STATUS = UUID.fromString("228bc002-35fd-875f-39fe-b2a394d28057")

        // EEG Service UUID
        internal val SERVICE_EXG = UUID.fromString("228beef0-35fd-875f-39fe-b2a394d28057")
        // EEG Characteristic UUIDs
        internal val CHAR_EXG_CONFIG = UUID.fromString("228beeff-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_EXG_SIGNAL =
                UUID.fromString("228beef1-35fd-875f-39fe-b2a394d28057")

        // To read the device information for the device information service.
        internal var SERVICE_DEVICE_INFO = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")

        // Characteristic UUID to read the each BLE Device's serial number.
        internal var CHAR_SERIAL_NUMBER = UUID.fromString("00002a25-0000-1000-8000-00805f9b34fb")

        // Characteristic UUID to read the BLE Device's software version.
        internal var CHAR_SOFTWARE_REV = UUID.fromString("00002a28-0000-1000-8000-00805f9b34fb")

        /** TO READ THE BLE DEVICE'S BATTERY LEVEL  */

        // To read the battery information form the Battery information service.
        internal val SERVICE_BATTERY_LEVEL = UUID.fromString("0000180F-0000-1000-8000-00805f9b34fb")

        // Characteristic to read the battery status value.
        internal val CHAR_BATTERY_LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

        internal val SERVICE_IMU = UUID.fromString("228ba3a0-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_IMU_SIGNAL = UUID.fromString("228ba3a5-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_IMU_CONFIG = UUID.fromString("228ba3af-35fd-875f-39fe-b2a394d28057")

        internal val SERVICE_PPG = UUID.fromString("228b40A0-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_PPG_DATA = UUID.fromString("228b40A1-35fd-875f-39fe-b2a394d28057")
        internal val CHAR_PPG_CONFIG = UUID.fromString("228b40AF-35fd-875f-39fe-b2a394d28057")

        /**
         * For BLE Wheelchair Control
         */
        internal val SERVICE_WHEELCHAIR_CONTROL =
                UUID.fromString("00009923-1212-efde-1523-785feabcd123")
        internal val CHAR_WHEELCHAIR_CONTROL =
                UUID.fromString("00009925-1212-efde-1523-785feabcd123")
    }
}