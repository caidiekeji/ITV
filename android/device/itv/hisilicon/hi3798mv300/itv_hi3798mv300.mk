# ITV OS product makefile — HiSilicon hi3798mv300
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/hisilicon/hi3798mv300/device.mk)

PRODUCT_NAME := itv_hi3798mv300
PRODUCT_DEVICE := itv_hi3798mv300
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (hi3798mv300)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=hi3798mv300
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=HiSilicon
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T3
