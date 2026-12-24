# ITV OS product makefile — Amlogic s905x4
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/amlogic/s905x4/device.mk)

PRODUCT_NAME := itv_s905x4
PRODUCT_DEVICE := itv_s905x4
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (s905x4)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=s905x4
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Amlogic
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T1
