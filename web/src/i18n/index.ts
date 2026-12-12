import i18n from "i18next";
import { initReactI18next } from "react-i18next";
import de from "./de.json";
import en from "./en.json";

const stored = localStorage.getItem("bw.lang");

i18n.use(initReactI18next).init({
  resources: { de: { translation: de }, en: { translation: en } },
  lng: stored === "en" ? "en" : "de", // German is the product default; the user setting overrides it
  fallbackLng: "de",
  interpolation: { escapeValue: false },
  returnNull: false,
});

i18n.on("languageChanged", (l) => {
  localStorage.setItem("bw.lang", l);
  document.documentElement.lang = l;
});
document.documentElement.lang = i18n.language;

export default i18n;
