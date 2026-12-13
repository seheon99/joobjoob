/** 은 after a word ending in a final consonant (받침), 는 otherwise; 는 for words not ending in Hangul. */
export function topicParticle(word: string) {
  const last = word.charCodeAt(word.length - 1) - 0xac00;
  return last >= 0 && last < 11172 && last % 28 ? "은" : "는";
}
