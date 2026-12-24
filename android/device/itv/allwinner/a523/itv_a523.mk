# ITV OS product makefile — Allwinner a523
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/allwinner/a523/device.mk)

PRODUCT_NAME := itv_a523
PRODUCT_DEVICE := itv_a523
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (a523)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=a523
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Allwinner
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T1
