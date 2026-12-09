// Bannergress banner (/bnrs/<id>) -> UMM mission set. Same conversion as the app's BannerToUmm.kt.
export function bannerToUmm(banner) {
  const missions = Object.entries(banner.missions ?? {})
    .sort((a, b) => Number(a[0]) - Number(b[0]))
    .map(([, mission]) => mission);
  let first = true;
  return {
    fileFormatVersion: 2,
    missionSetName: banner.title ?? "",
    missionSetDescription: banner.description ?? "",
    currentMission: 0,
    plannedBannerLength: missions.length,
    missions: missions.map((mission) => ({
      missionTitle: mission.title ?? "",
      missionDescription: mission.description ?? "",
      portals: (mission.steps ?? [])
        .filter((step) => step && step.poi)
        .map((step) => {
          const poi = step.poi;
          const located = poi.latitude != null && poi.longitude != null && poi.type !== "unavailable";
          const portal = {
            guid: poi.id ?? null,
            title: poi.title ?? "",
            description: "",
            imageUrl: poi.picture ?? null,
            isOrnamented: false,
            isStartPoint: first,
            location: located ? { latitude: poi.latitude, longitude: poi.longitude } : null,
            type: "PORTAL",
            objective: { type: step.objective === "enterPassphrase" ? "PASSPHRASE" : "HACK_PORTAL" },
          };
          first = false;
          return portal;
        }),
    })),
  };
}

export function combineUmm(name, sets) {
  const missions = sets.flatMap((set) => set.missions);
  return {
    fileFormatVersion: 2,
    missionSetName: name,
    missionSetDescription: "",
    currentMission: 0,
    plannedBannerLength: missions.length,
    missions,
  };
}
