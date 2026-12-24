# ITV OS product makefile — Amlogic s805
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/amlogic/s805/device.mk)

PRODUCT_NAME := itv_s805
PRODUCT_DEVICE := itv_s805
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (s805)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=s805
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Amlogic
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T4
