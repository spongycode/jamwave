import { render } from 'preact';
import './styles.css';
import * as s from './store';
import { parseAppInvite } from './lib/links';
import { JoinScreen } from './ui/JoinScreen';
import { RoomScreen } from './ui/RoomScreen';
import { Toast } from './ui/common';
import { DebugPanel } from './ui/DebugPanel';
import { debugEnabled } from './lib/debug';

// /app/?join=CODE[&server=...] comes from the /join/:code landing page.
const invite = parseAppInvite(location.search);
if (invite) {
  s.applyInvite(invite);
  history.replaceState(null, '', location.pathname);
}

void s.loadRemoteConfig();

function App() {
  return (
    <>
      {s.inRoom.value ? <RoomScreen /> : <JoinScreen />}
      <Toast />
      {debugEnabled && s.inRoom.value && <DebugPanel />}
    </>
  );
}

render(<App />, document.getElementById('root')!);

// Dev-only handle for inspecting sync state from the console; stripped from production builds.
if (import.meta.env.DEV) (window as unknown as { __jw: typeof s }).__jw = s;
