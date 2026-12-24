# ITV OS product makefile — Amlogic s905x
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/amlogic/s905x/device.mk)

PRODUCT_NAME := itv_s905x
PRODUCT_DEVICE := itv_s905x
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (s905x)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=s905x
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Amlogic
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T3
