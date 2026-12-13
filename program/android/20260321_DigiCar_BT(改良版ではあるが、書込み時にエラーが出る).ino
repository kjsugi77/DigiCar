#include "BluetoothSerial.h"

// モーター制御ピン（TB6612FNG）
#define MOTOR_A_IN1  26  // GPIO26
#define MOTOR_A_IN2  25  // GPIO25
#define MOTOR_A_PWM  33  // GPIO33
#define MOTOR_B_IN1  27  // GPIO27
#define MOTOR_B_IN2  14  // GPIO14
#define MOTOR_B_PWM  12  // GPIO12

// サーボモーター制御ピン（ステアリング）
#define SERVO_PIN    32  // GPIO32

// PWM設定 (サーボ用)
const int servoChannel = 0;
const int servoFreq = 50;     // 50Hz (サーボの標準)
const int servoRes = 16;      // 16bit精度

// Bluetooth設定
BluetoothSerial SerialBT;
const char* deviceName = "DigiCar_Control";

void setup() {
  Serial.begin(115200);
  
  // CPU周波数を80MHzに設定して安定化
  setCpuFrequencyMhz(80);
  
  // モーター制御ピンの設定
  pinMode(MOTOR_A_IN1, OUTPUT);
  pinMode(MOTOR_A_IN2, OUTPUT);
  pinMode(MOTOR_A_PWM, OUTPUT);
  pinMode(MOTOR_B_IN1, OUTPUT);
  pinMode(MOTOR_B_IN2, OUTPUT);
  pinMode(MOTOR_B_PWM, OUTPUT);
  
  // 【改善】サーボをハードウェアPWM (LEDC) で設定
  ledcSetup(servoChannel, servoFreq, servoRes);
  ledcAttachPin(SERVO_PIN, servoChannel);
  
  // 初期状態：停止
  stopMotors();
  setServoAngle(90); // 中央
  
  // Bluetooth起動
  SerialBT.begin(deviceName);
  
  // 【最重要】読み取りタイムアウトを10msに設定
  // これがないと readStringUntil が1秒間ループを止めてしまいます
  SerialBT.setTimeout(10);

  Serial.println("DigiCar Initialized & Bluetooth Ready");
}

void loop() {
  // Bluetoothデータがあるかチェック
  if (SerialBT.available()) {
    // 改行まで読み取り（setTimeout(10)により高速に応答）
    String command = SerialBT.readStringUntil('\n');
    command.trim();
    
    if (command.length() > 0) {
      parseCommand(command);
      // 正常に受け取ったことをアプリに通知（バッファ詰まり防止）
      SerialBT.println("OK");
    }
  }
  
  // yield()を入れてバックグラウンド処理（WiFi/BT等）に時間を割く
  yield();
}

// サーボ角度設定（ハードウェアPWM方式）
void setServoAngle(int angle) {
  if (angle < 60) angle = 60;
  if (angle > 120) angle = 120;
  
  // 50Hz (20ms周期) において
  // 0.5ms (500us) -> 0度   => (0.5 / 20) * 65536 = 1638
  // 2.5ms (2500us) -> 180度 => (2.5 / 20) * 65536 = 8192
  uint32_t duty = map(angle, 0, 180, 1638, 8192);
  ledcWrite(servoChannel, duty);
}

void parseCommand(String command) {
  char cmd = command.charAt(0);
  
  if (cmd == 'J' || cmd == 'j') {
    // ジョイスティック形式: J<speed>,<steering>,<direction>
    int firstComma = command.indexOf(',');
    int secondComma = command.indexOf(',', firstComma + 1);
    
    if (firstComma > 0 && secondComma > firstComma) {
      int speed = command.substring(1, firstComma).toInt();
      int steering = command.substring(firstComma + 1, secondComma).toInt();
      String direction = command.substring(secondComma + 1);
      
      setServoAngle(steering);
      
      if (speed > 5) {
        if (direction == "B") {
          moveBackwardWithSpeed(speed);
        } else {
          moveForwardWithSpeed(speed);
        }
      } else {
        stopMotors();
      }
    }
  } else if (cmd == 'S' || cmd == 's') {
    stopMotors();
  } else if (cmd == 'T' || cmd == 't') {
    int angle = command.substring(1).toInt();
    setServoAngle(angle);
  } else if (cmd == 'F' || cmd == 'f') {
    int speed = command.substring(1).toInt();
    moveForwardWithSpeed(speed);
  } else if (cmd == 'B' || cmd == 'b') {
    int speed = command.substring(1).toInt();
    moveBackwardWithSpeed(speed);
  }
}

// モーター制御
void moveForwardWithSpeed(int speedPercent) {
  int pwmValue = map(speedPercent, 0, 100, 0, 255);
  digitalWrite(MOTOR_A_IN1, HIGH);
  digitalWrite(MOTOR_A_IN2, LOW);
  analogWrite(MOTOR_A_PWM, pwmValue);
  digitalWrite(MOTOR_B_IN1, HIGH);
  digitalWrite(MOTOR_B_IN2, LOW);
  analogWrite(MOTOR_B_PWM, pwmValue);
}

void moveBackwardWithSpeed(int speedPercent) {
  int pwmValue = map(speedPercent, 0, 100, 0, 255);
  digitalWrite(MOTOR_A_IN1, LOW);
  digitalWrite(MOTOR_A_IN2, HIGH);
  analogWrite(MOTOR_A_PWM, pwmValue);
  digitalWrite(MOTOR_B_IN1, LOW);
  digitalWrite(MOTOR_B_IN2, HIGH);
  analogWrite(MOTOR_B_PWM, pwmValue);
}

void stopMotors() {
  digitalWrite(MOTOR_A_IN1, LOW);
  digitalWrite(MOTOR_A_IN2, LOW);
  analogWrite(MOTOR_A_PWM, 0);
  digitalWrite(MOTOR_B_IN1, LOW);
  digitalWrite(MOTOR_B_IN2, LOW);
  analogWrite(MOTOR_B_PWM, 0);
}