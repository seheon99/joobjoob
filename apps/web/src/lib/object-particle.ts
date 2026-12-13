/** 을 after a word ending in a final consonant (받침), 를 otherwise; 를 for words not ending in Hangul. */
export function objectParticle(word: string) {
  const last = word.charCodeAt(word.length - 1) - 0xac00;
  return last >= 0 && last < 11172 && last % 28 ? "을" : "를";
}
