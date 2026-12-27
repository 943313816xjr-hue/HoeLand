"""Build HoeLand using the user's installed Fabric 1.21.10 instance and JDK 21+."""
from pathlib import Path
from zipfile import ZipFile
import hashlib, os, sys, subprocess

root = Path(__file__).resolve().parent
os.chdir(root)
game = (Path(sys.argv[1]).expanduser() if len(sys.argv)>1 else Path.home()/'Library/Application Support/hmcl/.minecraft/versions/1.21.10-Fabric').resolve()
libraries = Path(sys.argv[2]).expanduser().resolve() if len(sys.argv)>2 else game.parent.parent/'libraries'
work = root/'build'/'dependencies'
work.mkdir(exist_ok=True,parents=True)
def run(*args):
    subprocess.run([str(x) for x in args],check=True)

def fetch(name,url,digest):
    file = work/name
    if not file.exists():
        run('curl','--retry','2','-fLsS',url,'-o',file)
    if hashlib.sha256(file.read_bytes()).hexdigest()!=digest:
        raise ValueError('Unexpected checksum: '+str(file))
    return file

def only(paths):
    hits=list(paths)
    if len(hits)!=1: raise RuntimeError('Expected a single matching installed Fabric dependency, found '+str(hits))
    return hits[0]

client = only((game/'.fabric/remappedJars').glob('minecraft-1.21.10-0.20.1/client-intermediary.jar'))
loader = only((libraries/'net/fabricmc/fabric-loader/0.20.1').glob('fabric-loader-0.20.1.jar'))
apis = sorted((game/'.fabric/processedMods').glob('fabric-*.jar'))
if not apis: raise RuntimeError('Run Minecraft with Fabric API first')
remapper = fetch('tr.jar','https://maven.fabricmc.net/net/fabricmc/tiny-remapper/0.11.2/tiny-remapper-0.11.2-fat.jar','0376b17b92f858956e018da672affb5485c18085db681f9547664996e82b6688')
yarn = fetch('yarn.jar','https://maven.fabricmc.net/net/fabricmc/yarn/1.21.10+build.3/yarn-1.21.10+build.3-v2.jar','fcd23951b6d1f4a82a4887a6adc6bce40ec5a9e2fc21c528727fadb54a7394c7')
mapping = work/'yarn.tiny'
with ZipFile(yarn) as z: mapping.write_bytes(z.read('mappings/mappings.tiny'))
with ZipFile(loader) as z:
    extras=work/'extras.jar'
    extras.write_bytes(z.read(only(n for n in z.namelist() if n.startswith('META-INF/jars/mixinextras-fabric') and n.endswith('.jar'))))

api_i=work/'fabric-api-intermediary.jar'
with ZipFile(api_i,'w') as aggregate:
    for jar in apis:
        with ZipFile(jar) as z:
            for name in z.namelist():
                if name.startswith('net/fabricmc/fabric/api/') and name.endswith('.class'):
                    aggregate.writestr(name,z.read(name))

def remap(source,destination,source_ns,dest_ns,*cp):
    destination.unlink(missing_ok=True)
    run('java','-jar',remapper,source,destination,mapping,source_ns,dest_ns,*cp)
mc=work/'minecraft-named.jar'
api=work/'fabric-api-named.jar'
remap(client,mc,'intermediary','named')
remap(api_i,api,'intermediary','named',client)
cp=os.pathsep.join(str(x) for x in [mc,api,extras,loader,*sorted(libraries.rglob('*.jar'))])
import tempfile
with tempfile.TemporaryDirectory(dir=work) as classes:
    run('javac','--release','21','-proc:none','-encoding','UTF-8','-classpath',cp,'-d',classes,*sorted(Path('src/main/java').rglob('*.java')))
    run('jar','cf',work/'named.jar','-C',classes,'.','-C','src/main/resources','.')
output=root/'build'/'HoeLand-Fabric-1.21.10-2.0.0-beta.6.jar'
remap(work/'named.jar',output,'named','intermediary',mc,api)
print(output)
