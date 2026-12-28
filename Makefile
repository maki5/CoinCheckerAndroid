SHELL := /bin/bash
.DEFAULT_GOAL := help

# Gradle 8.9/AGP 8.5 need JDK 17. An explicit JAVA_HOME command-line override wins.
JDK17_HOME ?= $(shell /usr/libexec/java_home -v 17 2>/dev/null)
export JAVA_HOME := $(if $(JDK17_HOME),$(JDK17_HOME),$(JAVA_HOME))
export PATH := $(JAVA_HOME)/bin:$(PATH)

ANDROID_HOME ?= $(HOME)/Library/Android/sdk
export ANDROID_HOME
export ANDROID_SDK_ROOT ?= $(ANDROID_HOME)

GRADLE ?= ./gradlew
ADB ?= $(ANDROID_HOME)/platform-tools/adb
EMULATOR ?= $(ANDROID_HOME)/emulator/emulator
AVD_MANAGER ?= $(shell find "$(ANDROID_HOME)/cmdline-tools" -type f -name avdmanager 2>/dev/null | sort | tail -n 1)
SDK_MANAGER ?= $(shell find "$(ANDROID_HOME)/cmdline-tools" -type f -name sdkmanager 2>/dev/null | sort | tail -n 1)
DEVICE_SERIAL ?=
ADB_CMD = $(ADB)$(if $(strip $(DEVICE_SERIAL)), -s $(DEVICE_SERIAL),)

# The existing local AVD is test_device. Override these for another machine/AVD.
AVD_NAME ?= test_device
ANDROID_API ?= 36
SYSTEM_IMAGE ?= system-images;android-$(ANDROID_API);google_apis;arm64-v8a
APP_ID ?= com.coinchecker.android
ABI ?= arm64-v8a
APK ?= app/build/outputs/apk/debug/app-$(ABI)-debug.apk
EMULATOR_LOG ?= /tmp/coinchecker-$(AVD_NAME)-emulator.log

.PHONY: help build test androidTest test-emulator lint validate clean devices \
	emulator-list emulator-system-image emulator-create emulator-start emulator-wait \
	emulator-stop emulator-run install run

help:
	@echo "CoinCheckerAndroid Makefile"
	@echo ""
	@echo "Build and checks:"
	@echo "  make build          Assemble per-ABI debug APKs"
	@echo "  make test           Run JVM unit tests"
	@echo "  make androidTest    Run instrumentation tests on a connected device"
	@echo "  make test-emulator  Wait for the emulator, then run instrumentation tests"
	@echo "  make lint           Run Android lint"
	@echo "  make validate       Assemble, run unit tests, and run lint"
	@echo "  make clean          Clean Gradle build outputs"
	@echo ""
	@echo "Devices and emulator:"
	@echo "  make devices          List connected devices"
	@echo "  make emulator-list    List available AVDs"
	@echo "  make emulator-system-image  Install the configured system image"
	@echo "  make emulator-create  Create the configured AVD"
	@echo "  make emulator-start   Start the configured AVD"
	@echo "  make emulator-wait    Wait until the emulator finishes booting"
	@echo "  make emulator-stop    Stop the connected emulator"
	@echo "  make emulator-run     Start, wait, install, and launch the app"
	@echo "  make install          Install the debug APK for ABI on a connected device"
	@echo "  make run              Launch the app on a connected device"
	@echo ""
	@echo "Configuration: AVD_NAME=$(AVD_NAME), DEVICE_SERIAL=$(DEVICE_SERIAL), ABI=$(ABI)"
	@echo "Override variables with: make AVD_NAME=<avd> DEVICE_SERIAL=<serial> ABI=<abi> <target>"

build:
	$(GRADLE) --no-daemon :app:assembleDebug

test:
	$(GRADLE) --no-daemon :app:testDebugUnitTest

androidTest:
	$(GRADLE) --no-daemon :app:connectedDebugAndroidTest

test-emulator: emulator-wait
	$(GRADLE) --no-daemon :app:connectedDebugAndroidTest

lint:
	$(GRADLE) --no-daemon :app:lintDebug

validate:
	$(GRADLE) --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug

clean:
	$(GRADLE) --no-daemon clean

devices:
	$(ADB) devices -l

emulator-list:
	"$(EMULATOR)" -list-avds

emulator-system-image:
	@if [ -z "$(SDK_MANAGER)" ] || [ ! -x "$(SDK_MANAGER)" ]; then \
		echo "sdkmanager not found; install Android SDK Command-line Tools." >&2; \
		exit 1; \
	fi
	"$(SDK_MANAGER)" "$(SYSTEM_IMAGE)"

emulator-create:
	@if [ -z "$(AVD_MANAGER)" ] || [ ! -x "$(AVD_MANAGER)" ]; then \
		echo "avdmanager not found; install Android SDK Command-line Tools." >&2; \
		exit 1; \
	fi
	@if "$(EMULATOR)" -list-avds | grep -qx "$(AVD_NAME)"; then \
		echo "AVD $(AVD_NAME) already exists"; \
	else \
		printf 'no\n' | "$(AVD_MANAGER)" create avd -n "$(AVD_NAME)" -k "$(SYSTEM_IMAGE)" --force; \
	fi

emulator-start:
	@if pgrep -f "[e]mulator.*-avd $(AVD_NAME)" >/dev/null 2>&1; then \
		echo "Emulator $(AVD_NAME) is already running"; \
	else \
		echo "Starting emulator $(AVD_NAME)..."; \
		nohup "$(EMULATOR)" -avd "$(AVD_NAME)" -no-snapshot > "$(EMULATOR_LOG)" 2>&1 & \
		echo "Emulator log: $(EMULATOR_LOG)"; \
	fi

emulator-wait:
	@for i in $$(seq 1 60); do \
		boot="$$($(ADB_CMD) shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')"; \
		if [ "$$boot" = "1" ]; then \
			echo "Emulator is ready"; \
			exit 0; \
		fi; \
		sleep 2; \
	done; \
	echo "Timed out waiting for emulator $(AVD_NAME)" >&2; \
	exit 1

emulator-stop:
	@$(ADB_CMD) emu kill

install: build
	$(ADB_CMD) install -r "$(APK)"

run: install
	$(ADB_CMD) shell am start -W -n "$(APP_ID)/.MainActivity"

.NOTPARALLEL: emulator-run
emulator-run: emulator-start emulator-wait install
	$(ADB_CMD) shell am start -W -n "$(APP_ID)/.MainActivity"
