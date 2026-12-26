"""Build with the local JDK and Android SDK. No Gradle downloads or sibling project required."""
from pathlib import Path
import os, sys, subprocess, shutil, hashlib, tempfile, zipfile, re
from xml.etree import ElementTree as ET

root=Path(__file__).resolve().parent
src=root/'app/src/main'
tools=Path(r'D:\999ROBOT\android-toolchain')
sdk=Path(os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT') or tools/'sdk')
jdk=Path(os.getenv('JAVA_HOME') or tools/'jdk-17.0.21.1+2')/'bin'
bt=sdk/'build-tools'/'35.0.0'
android=sdk/'platforms/android-36/android.jar'
dest=root/'dist'
key=root/'.local/xiaomo-test-debug.jks'
main='com.robot999.xiaomotest'
def run(*args,cwd=None,capture=False):
    return subprocess.run(list(map(str,args)),cwd=cwd,check=True,
       stdout=subprocess.PIPE if capture else None).stdout
def build(d):
    aapt=bt/'aapt2.exe'
    java=jdk/'java.exe'
    javac=jdk/'javac.exe'
    for tool in [java,javac,android,aapt,bt/'lib/d8.jar',bt/'lib/apksigner.jar',bt/'zipalign.exe']:
        if not tool.is_file(): raise FileNotFoundError(tool)
    tree=ET.parse(src/'AndroidManifest.xml')
    assert tree.getroot().attrib['package']==main
    perms={p.attrib['{http://schemas.android.com/apk/res/android}name'].split('.')[-1] for p in tree.findall('uses-permission')}
    assert perms=={'BLUETOOTH','BLUETOOTH_ADMIN','ACCESS_FINE_LOCATION','BLUETOOTH_SCAN','BLUETOOTH_CONNECT'}
    shutil.copytree(src,d/'src')
    shutil.copytree(root/'tests',d/'tests')
    (d/'classes').mkdir()
    models=['Drive','ArmJog','SpeechPhrases','ScopeData','RailEvidence','HistoryData','BleReport','PairingGate','BleCompat','SampleQuality','LaunchEvidence']
    suites=[name+'Test' for name in models if name not in ('ScopeData',)]+['TapReleaseTest','BoundedTapTest','HoldRenewalTest','ForwardPowerTest','TimedDriveTest']
    run(javac,'--release','8','-encoding','UTF-8','-d','tests',
        *['src/java/com/robot999/xiaomotest/'+s+'.java' for s in models],
        *['tests/'+s+'.java' for s in suites],cwd=d)
    for test in suites:run(java,'-ea','-cp','tests',main+'.'+test,cwd=d)
    run(aapt,'compile','--dir','src/res','-o','resources.zip',cwd=d)
    run(aapt,'link','-I',android,'--manifest','src/AndroidManifest.xml','--java','gen','-o','linked.apk','resources.zip',cwd=d)
    sources=[p.relative_to(d) for path in ['src/java','gen'] for p in (d/path).rglob('*.java')]
    run(javac,'--release','8','-encoding','UTF-8','-classpath',android,'-d','classes',*sources,cwd=d)
    run(jdk/'jar.exe','cf','java.jar','-C','classes','.',cwd=d)
    run(java,'-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','26','--lib',android,'--output','dex.zip','java.jar',cwd=d)
    with zipfile.ZipFile(d/'dex.zip') as dex, zipfile.ZipFile(d/'linked.apk','a') as apk:
        for file in dex.namelist():
            if file.endswith('.dex'):apk.writestr(file,dex.read(file),compress_type=zipfile.ZIP_DEFLATED)
    run(bt/'zipalign.exe','-f','4','linked.apk','aligned.apk',cwd=d)
    key.parent.mkdir(exist_ok=True)
    if not key.is_file():
        run(jdk/'keytool.exe','-genkeypair','-keystore',key,'-storetype','JKS','-alias','androiddebugkey',
            '-storepass','android','-keypass','android','-dname','CN=Android Debug,O=Xiaomo Test,C=CN',
            '-keyalg','RSA','-keysize','2048','-validity','10000','-noprompt',cwd=d)
    signer=bt/'lib/apksigner.jar'
    run(java,'-jar',signer,'sign','--ks',key,'--ks-pass','pass:android','--key-pass','pass:android',
        '--out','app.apk','aligned.apk',cwd=d)
    run(java,'-jar',signer,'verify','--verbose','--print-certs','app.apk',cwd=d)
    check=run(bt/'aapt.exe','dump','badging','app.apk',cwd=d,capture=True)
    assert ("package: name='"+main+"'").encode() in check and '小墨测试'.encode() in check
    assert b'android.permission.INTERNET' not in check
    dest.mkdir(exist_ok=True)
    version=tree.getroot().attrib['{http://schemas.android.com/apk/res/android}versionName']
    image=dest/f'XiaomoTest-{version}.apk'
    shutil.copyfile(d/'app.apk',image)
    print('APK',image, image.stat().st_size,'SHA256',hashlib.sha256(image.read_bytes()).hexdigest())
if __name__=='__main__':
    with tempfile.TemporaryDirectory(prefix='xiaomo-car-') as tmp:build(Path(tmp))
