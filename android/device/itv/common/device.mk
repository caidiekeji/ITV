# Shared ITV device config (all SoCs).
PRODUCT_COPY_FILES += device/itv/common/init.itv.rc:$(TARGET_COPY_OUT_SYSTEM)/etc/init/init.itv.rc
# Boot animation (PRD FR-14: <=2s; 1920x1080@30fps, 54 frames = 1.80s). Entries are STORED.
PRODUCT_COPY_FILES += device/itv/common/bootanimation/bootanimation.zip:$(TARGET_COPY_OUT_SYSTEM)/media/bootanimation.zip
