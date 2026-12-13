package com.example.digicar1

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.*
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private val DEVICE_NAME = "DigiCar_Control"
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bluetoothSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private var inputStream: InputStream? = null

    private lateinit var statusTextView: TextView
    private lateinit var connectButton: Button
    private lateinit var settingsButton: Button
    private lateinit var commandTextView: TextView
    private lateinit var joystickThrottle: JoystickView
    private lateinit var joystickSteering: JoystickView

    @Volatile private var isConnected = false
    private var isConnecting = false
    private var autoReconnectEnabled = false
    
    private var communicationThread: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val SEND_INTERVAL_MS = 100L
    private val RECONNECT_DELAY_MS = 500L

    // Current target state
    @Volatile private var targetSpeed = 0
    @Volatile private var targetDirection = "S"
    @Volatile private var targetSteering = 90
    
    private var maxSpeedLimit = 0.8f // デフォルト 80%

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        statusTextView = findViewById(R.id.statusTextView)
        connectButton = findViewById(R.id.connectButton)
        settingsButton = findViewById(R.id.settingsButton)
        commandTextView = findViewById(R.id.commandTextView)
        joystickThrottle = findViewById(R.id.joystickThrottle)
        joystickSteering = findViewById(R.id.joystickSteering)

        joystickThrottle.axisMode = 1
        joystickSteering.axisMode = 2

        settingsButton.setOnClickListener {
            showSpeedSettingsDialog()
        }

        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        connectButton.setOnClickListener {
            if (isConnected || isConnecting) {
                autoReconnectEnabled = false
                disconnect()
            } else {
                autoReconnectEnabled = true
                checkPermissionsAndConnect()
            }
        }

        joystickThrottle.setOnJoystickMoveListener(object : JoystickView.OnJoystickMoveListener {
            override fun onValueChanged(x: Float, y: Float) {
                // 制限速度を掛けて計算
                targetSpeed = (abs(y) * 100 * maxSpeedLimit).toInt()
                targetDirection = when {
                    y > 0.15f -> "F"
                    y < -0.15f -> "B"
                    else -> "S"
                }
                updateDisplayText()
            }
        })

        joystickSteering.setOnJoystickMoveListener(object : JoystickView.OnJoystickMoveListener {
            override fun onValueChanged(x: Float, y: Float) {
                targetSteering = (90 + (x * 30)).toInt()
                updateDisplayText()
            }
        })
    }

    private fun showSpeedSettingsDialog() {
        val speeds = arrayOf("100%", "80%", "70%", "60%", "50%", "40%")
        val currentSelection = when(maxSpeedLimit) {
            1.0f -> 0
            0.8f -> 1
            0.7f -> 2
            0.6f -> 3
            0.5f -> 4
            0.4f -> 5
            else -> 1
        }

        AlertDialog.Builder(this)
            .setTitle("最大速度の設定")
            .setSingleChoiceItems(speeds, currentSelection) { dialog, which ->
                maxSpeedLimit = when(which) {
                    0 -> 1.0f
                    1 -> 0.8f
                    2 -> 0.7f
                    3 -> 0.6f
                    4 -> 0.5f
                    5 -> 0.4f
                    else -> 0.8f
                }
                dialog.dismiss()
                updateDisplayText()
                Toast.makeText(this, "最大速度を ${speeds[which]} に設定しました", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun updateDisplayText() {
        val throttleInfo = if (targetDirection == "S") "停止" else "${if (targetDirection == "F") "前進" else "後退"} ${targetSpeed}%"
        val maxSpeedInfo = (maxSpeedLimit * 100).toInt()
        runOnUiThread {
            commandTextView.text = "指示: $throttleInfo | ハンドル: $targetSteering | 最大速度制限: $maxSpeedInfo%"
        }
    }

    private fun startCommunication() {
        communicationThread = Thread {
            val buffer = ByteArray(1024)
            var lastSentTime = 0L
            
            try {
                while (isConnected) {
                    val currentTime = System.currentTimeMillis()
                    
                    // Send command every 100ms
                    if (currentTime - lastSentTime >= SEND_INTERVAL_MS) {
                        val speed = if (targetDirection == "S") 0 else targetSpeed
                        val dir = if (targetDirection == "B") "B" else "F"
                        val command = "J$speed,$targetSteering,$dir\n"
                        
                        outputStream?.write(command.toByteArray(Charsets.UTF_8))
                        outputStream?.flush()
                        lastSentTime = currentTime
                    }
                    
                    // Non-blocking read to clear ESP32's "OK\n" responses
                    if (inputStream?.available() ?: 0 > 0) {
                        inputStream?.read(buffer)
                    }
                    
                    Thread.sleep(10) // Small sleep to prevent high CPU usage
                }
            } catch (e: Exception) {
                if (isConnected) {
                    handleDisconnection("通信エラー: ${e.message}")
                }
            }
        }.apply { start() }
    }

    private fun handleDisconnection(reason: String) {
        if (!isConnected && !isConnecting) return
        isConnected = false
        
        runOnUiThread {
            findViewById<androidx.constraintlayout.widget.ConstraintLayout>(R.id.main)?.setBackgroundColor(Color.parseColor("#FFE0E0"))
            statusTextView.text = "⚠️ 切断: $reason"
            statusTextView.setTextColor(Color.RED)
            if (autoReconnectEnabled) {
                mainHandler.postDelayed({ if (autoReconnectEnabled) connectToDevice() }, RECONNECT_DELAY_MS)
            }
        }
        cleanupSocket()
    }

    @SuppressLint("MissingPermission")
    private fun connectToDevice() {
        if (isConnecting) return
        isConnecting = true
        
        val device = bluetoothAdapter?.bondedDevices?.find { it.name == DEVICE_NAME }
        if (device != null) {
            statusTextView.text = "接続試行中..."
            Thread {
                try {
                    cleanupSocket()
                    bluetoothSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                    bluetoothSocket?.connect()
                    outputStream = bluetoothSocket?.outputStream
                    inputStream = bluetoothSocket?.inputStream
                    
                    isConnected = true
                    isConnecting = false
                    
                    runOnUiThread {
                        findViewById<androidx.constraintlayout.widget.ConstraintLayout>(R.id.main)?.setBackgroundColor(Color.WHITE)
                        statusTextView.text = "✅ 接続中: $DEVICE_NAME"
                        statusTextView.setTextColor(Color.parseColor("#006400"))
                        connectButton.text = "切断"
                        startCommunication()
                    }
                } catch (e: IOException) {
                    isConnecting = false
                    runOnUiThread {
                        statusTextView.text = "再接続待ち..."
                        if (autoReconnectEnabled) {
                            mainHandler.postDelayed({ if (autoReconnectEnabled) connectToDevice() }, RECONNECT_DELAY_MS)
                        }
                    }
                }
            }.start()
        } else {
            isConnecting = false
            runOnUiThread { statusTextView.text = "デバイス未発見: $DEVICE_NAME" }
        }
    }

    private fun cleanupSocket() {
        try { bluetoothSocket?.close() } catch (e: Exception) {}
        bluetoothSocket = null
        outputStream = null
        inputStream = null
    }

    private fun disconnect() {
        autoReconnectEnabled = false
        isConnected = false
        isConnecting = false
        cleanupSocket()
        runOnUiThread {
            findViewById<androidx.constraintlayout.widget.ConstraintLayout>(R.id.main)?.setBackgroundColor(Color.WHITE)
            statusTextView.text = "切断済み"
            statusTextView.setTextColor(Color.BLACK)
            connectButton.text = "接続"
        }
    }

    private fun checkPermissionsAndConnect() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.ACCESS_FINE_LOCATION)
        }
        
        if (permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            connectToDevice()
        } else {
            requestPermissionLauncher.launch(permissions)
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.all { g -> g }) connectToDevice()
    }

    override fun onDestroy() {
        super.onDestroy()
        disconnect()
    }
}
