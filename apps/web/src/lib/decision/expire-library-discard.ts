import { session } from "./session";

export function expireLibraryDiscard(id: number) {
  if (session.getState().libraryDiscard?.id === id)
    session.setState({ libraryDiscard: null });
}
