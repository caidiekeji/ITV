# ITV OS product makefile — HiSilicon hi3798mv100
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/hisilicon/hi3798mv100/device.mk)

PRODUCT_NAME := itv_hi3798mv100
PRODUCT_DEVICE := itv_hi3798mv100
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (hi3798mv100)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=hi3798mv100
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=HiSilicon
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T4
