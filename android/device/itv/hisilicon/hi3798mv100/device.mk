# Per-SoC device config — HiSilicon hi3798mv100
$(call inherit-product, device/itv/common/device.mk)

# Reference suite for tier T4: Legacy Kit（T4/API<21 走应用覆盖）
PRODUCT_PACKAGES += ITVLauncher4 ITVStoreLegacy ITVMaintainerLegacy ITVDiagLegacy

PRODUCT_COPY_FILES += \
    device/itv/hisilicon/hi3798mv100/keylayout/Vendor_0001_Product_0001.kl:$(TARGET_COPY_OUT_SYSTEM)/usr/keylayout/Vendor_0001_Product_0001.kl
PRODUCT_COPY_FILES += \
    device/itv/hisilicon/hi3798mv100/vendor_hooks.json:$(TARGET_COPY_OUT_SYSTEM)/etc/itv/vendor_hooks.json

PRODUCT_PACKAGE_OVERLAYS += device/itv/hisilicon/hi3798mv100/overlays
