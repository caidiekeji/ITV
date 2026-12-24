# Per-SoC device config — HiSilicon hi3798mv300
$(call inherit-product, device/itv/common/device.mk)

# Reference suite for tier T3: 主套件（7 APK）
PRODUCT_PACKAGES += ITVLauncher ITVSettings ITVStore ITVMaintainer ITVOta ITVDiag ITVSetup

PRODUCT_COPY_FILES += \
    device/itv/hisilicon/hi3798mv300/keylayout/Vendor_0001_Product_0001.kl:$(TARGET_COPY_OUT_SYSTEM)/usr/keylayout/Vendor_0001_Product_0001.kl
PRODUCT_COPY_FILES += \
    device/itv/hisilicon/hi3798mv300/vendor_hooks.json:$(TARGET_COPY_OUT_SYSTEM)/etc/itv/vendor_hooks.json

PRODUCT_PACKAGE_OVERLAYS += device/itv/hisilicon/hi3798mv300/overlays
