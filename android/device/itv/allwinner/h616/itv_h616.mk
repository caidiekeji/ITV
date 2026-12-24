# ITV OS product makefile — Allwinner h616
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/allwinner/h616/device.mk)

PRODUCT_NAME := itv_h616
PRODUCT_DEVICE := itv_h616
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (h616)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=h616
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Allwinner
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T2
