# ITV OS product makefile — Rockchip rk3368
$(call inherit-product, device/itv/common/itv_common.mk)
$(call inherit-product, device/itv/rockchip/rk3368/device.mk)

PRODUCT_NAME := itv_rk3368
PRODUCT_DEVICE := itv_rk3368
PRODUCT_BRAND := ITV
PRODUCT_MODEL := ITV Box (rk3368)
PRODUCT_MANUFACTURER := ITV
PRODUCT_LOCALES := zh_CN,en_US
PRODUCT_PROPERTY_OVERRIDES += ro.itv.soc=rk3368
PRODUCT_PROPERTY_OVERRIDES += ro.itv.vendor=Rockchip
PRODUCT_PROPERTY_OVERRIDES += ro.itv.tier=T3
