# Per-SoC device config — {{VENDOR}} {{SOC}}
$(call inherit-product, device/itv/common/device.mk)

# Reference suite for tier {{TIER}}: {{SUITE_NOTE}}
PRODUCT_PACKAGES += {{SUITE}}

PRODUCT_COPY_FILES += \
    device/itv/{{VENDOR_LOWER}}/{{SOC}}/keylayout/Vendor_0001_Product_0001.kl:$(TARGET_COPY_OUT_SYSTEM)/usr/keylayout/Vendor_0001_Product_0001.kl
PRODUCT_COPY_FILES += \
    device/itv/{{VENDOR_LOWER}}/{{SOC}}/vendor_hooks.json:$(TARGET_COPY_OUT_SYSTEM)/etc/itv/vendor_hooks.json

PRODUCT_PACKAGE_OVERLAYS += device/itv/{{VENDOR_LOWER}}/{{SOC}}/overlays
