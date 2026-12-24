# ITV sepolicy placeholder

Policy rules must be authored and validated inside a full AOSP build (neverallow = 0).
Nothing here is verified outside AOSP; do not ship permissive builds (PRD FR-12).
Until then ITV apps run in the platform app domain with only public permissions.
