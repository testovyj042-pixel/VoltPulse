# VoltPulse

Монитор реальной мощности зарядки Android-устройства.

## Что показывает

- **Мощность** в Ваттах (|ток| × напряжение)
- **Ток** батареи в мА
- **Напряжение** батареи в мВ
- **Температуру** батареи и CPU
- **Память**: использовано и всего, в МБ
- **Тест зарядки 15 с**: средняя, минимальная и максимальная мощность за 15 секунд

## Как это устроено

- **Kotlin + Jetpack Compose** для интерфейса.
- **C++17 через NDK/CMake** (`app/src/main/cpp/native-lib.cpp`) читает `/sys/class/power_supply/battery/`, термозоны CPU и `/proc/meminfo`.
- Если доступ к sysfs закрыт, данные берутся из Android API (`BatteryManager`, `ActivityManager`).

## Сборка через GitHub Actions

1. Загрузите `VoltPulse.zip` в корень репозитория.
2. Workflow **Unpack VoltPulse** распакует архив и удалит его.
3. Workflow **Build APK** соберёт `app-debug.apk`.
4. APK появится в разделе **Releases** и в **Actions → Artifacts**.

## Требования

- Android 8.0 (API 26) и новее.
- Для установки APK разрешите установку из неизвестных источников.

## Локальная сборка

```bash
gradle :app:assembleDebug
```

Нужны JDK 17, Android SDK (platform 34, build-tools 34.0.0), NDK 26.1.10909125 и CMake 3.22.1.
