#include <jni.h>
#include <cmath>
#include <cstdio>
#include <cstring>

namespace {

// Reads the first number from a sysfs/proc file and divides it by `scale`.
// Returns NaN if the file cannot be opened or parsed (e.g. access denied).
double readNumber(const char* path, double scale) {
    FILE* f = std::fopen(path, "r");
    if (!f) return NAN;
    double v = NAN;
    if (std::fscanf(f, "%lf", &v) != 1) v = NAN;
    std::fclose(f);
    return std::isnan(v) ? NAN : v / scale;
}

// Looks for a thermal zone whose type starts with "cpu" and returns its temperature in °C.
double readCpuTemp() {
    char path[96];
    char type[64];
    for (int i = 0; i < 40; ++i) {
        std::snprintf(path, sizeof(path), "/sys/class/thermal/thermal_zone%d/type", i);
        FILE* f = std::fopen(path, "r");
        if (!f) continue;
        bool isCpu = std::fgets(type, sizeof(type), f) != nullptr && std::strncmp(type, "cpu", 3) == 0;
        std::fclose(f);
        if (isCpu) {
            std::snprintf(path, sizeof(path), "/sys/class/thermal/thermal_zone%d/temp", i);
            double t = readNumber(path, 1000.0);
            if (!std::isnan(t)) return t;
        }
    }
    return NAN;
}

// Reads MemTotal and MemAvailable from /proc/meminfo, in MB.
void readMeminfo(double& totalMb, double& availMb) {
    totalMb = NAN;
    availMb = NAN;
    FILE* f = std::fopen("/proc/meminfo", "r");
    if (!f) return;
    char line[256];
    while (std::fgets(line, sizeof(line), f)) {
        unsigned long kb = 0;
        if (std::sscanf(line, "MemTotal: %lu kB", &kb) == 1) {
            totalMb = kb / 1024.0;
        } else if (std::sscanf(line, "MemAvailable: %lu kB", &kb) == 1) {
            availMb = kb / 1024.0;
        }
    }
    std::fclose(f);
}

}  // namespace

// Returns [currentMa, voltageMv, batteryTempC, cpuTempC, memTotalMb, memAvailMb].
// Unavailable values are NaN; Kotlin falls back to Android APIs for those.
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_example_voltpulse_Native_readSample(JNIEnv* env, jobject /*thiz*/) {
    jdouble values[6];
    values[0] = readNumber("/sys/class/power_supply/battery/current_now", 1000.0);  // uA -> mA
    values[1] = readNumber("/sys/class/power_supply/battery/voltage_now", 1000.0);  // uV -> mV
    values[2] = readNumber("/sys/class/power_supply/battery/temp", 10.0);           // 0.1 C -> C
    values[3] = readCpuTemp();
    readMeminfo(values[4], values[5]);

    jdoubleArray out = env->NewDoubleArray(6);
    if (out) env->SetDoubleArrayRegion(out, 0, 6, values);
    return out;
}
