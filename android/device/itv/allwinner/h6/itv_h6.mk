# ITV OS product makefile — Allwinner h6
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/allwinner/h6/device.mk)

PRODUCT_NAME := itv_h6
PRODUCT_DEVICE := itv_h6
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (h6)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=h6
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Allwinner
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T2
