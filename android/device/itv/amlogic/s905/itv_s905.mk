# ITV OS product makefile — Amlogic s905
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/amlogic/s905/device.mk)

PRODUCT_NAME := itv_s905
PRODUCT_DEVICE := itv_s905
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (s905)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=s905
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Amlogic
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T4
