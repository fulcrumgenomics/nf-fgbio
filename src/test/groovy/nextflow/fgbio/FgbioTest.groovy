package nextflow.fgbio

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.Manifest

import nextflow.Channel
import nextflow.plugin.Plugins
import nextflow.plugin.TestPluginDescriptorFinder
import nextflow.plugin.TestPluginManager
import nextflow.plugin.extension.PluginExtensionProvider
import org.pf4j.PluginDescriptorFinder
import spock.lang.Shared
import test.Dsl2Spec
import test.MockScriptRunner

/** Unit tests for the nf-fgbio plugin that use virtual file systems and mocking to run. */
class FgbioTest extends Dsl2Spec{

    /** Share the plugin mode across all features in this specification. */
    @Shared String pluginsMode

    /** Setup the test class by loading all plugins. */
    def setup() {
        PluginExtensionProvider.reset()
        pluginsMode = System.getProperty('pf4j.mode')
        System.setProperty('pf4j.mode', 'dev')
        Path root = Path.of('.').toAbsolutePath().normalize()
        def manager = new TestPluginManager(root) {
            @Override
            protected PluginDescriptorFinder createPluginDescriptorFinder() {
                return new TestPluginDescriptorFinder() {
                    @Override
                    protected Manifest readManifestFromDirectory(Path pluginPath) {
                        if (!Files.isDirectory(pluginPath))
                            return null
                        def manifestPath = pluginPath.resolve('build/tmp/jar/MANIFEST.MF')
                        if (!Files.exists(manifestPath))
                            return null
                        def input = Files.newInputStream(manifestPath)
                        return new Manifest(input)
                    }
                }
            }
        }
        Plugins.init(root, 'dev', manager)
    }

    /** Cleanup the test class by unloading and resetting all plugins. */
    def cleanup() {
        Plugins.stop()
        PluginExtensionProvider.reset()
        pluginsMode ? System.setProperty('pf4j.mode',pluginsMode) : System.clearProperty('pf4j.mode')
    }

    def 'should have the plugin installed but not imported and raise no exception if a fgbio is not found' () {
        when:
            String SCRIPT= '''
                channel.of('hi-mom')
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val == 'hi-mom'
            result.val == Channel.STOP
    }

    def 'should import the plugin and not raise an exception if a fgbio is not found but unused' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of('hi-mom')
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val == 'hi-mom'
            result.val == Channel.STOP
    }

    def 'should import the plugin and raise no exceptions when fgbio is found' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of('hi-mom')
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val == 'hi-mom'
            result.val == Channel.STOP
    }

    def 'should import the plugin and by default throw an exception for an invalid read structure' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of(readStructure("M1231"))
            '''
        and:
            new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            thrown IllegalArgumentException
    }

    def 'should import the plugin and return the correct value for a valid read structure' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of(readStructure('12M138T'))
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val.toString() == "12M138T"
            result.val == Channel.STOP
    }


    def 'should return the read segments documented in the README' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of("12M138T", "4M3S12B100T").map { it -> readStructure(it).segments().toString() }
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val == "Vector(12M, 138T)"
            result.val == "Vector(4M, 3S, 12B, 100T)"
            result.val == Channel.STOP
    }

    def 'should allow a variable length segment that is not the last segment' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of(readStructure('10M+T10B').segments().toString())
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val == "Vector(10M, +T, 10B)"
            result.val == Channel.STOP
    }

    def 'should throw an exception for a read structure with more than one variable length segment' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                channel.of(readStructure('+M+T'))
            '''
        and:
            new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            thrown IllegalArgumentException
    }

    def 'should exclude skip segments when extracting bases unless asked to include them' () {
        when:
            String SCRIPT = '''
                include { readStructure } from 'plugin/nf-fgbio'
                def rs    = readStructure('4M3S12B+T')
                def bases = 'AAAACCCGGGGGGGGGGGGTTTTTTTTTT'
                def join  = { subs -> (0..<subs.size()).collect { i -> subs.apply(i).bases() }.join(',') }
                channel.of(join(rs.extract(bases)), join(rs.extract(bases, true)))
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val == "AAAA,GGGGGGGGGGGG,TTTTTTTTTT"
            result.val == "AAAA,CCC,GGGGGGGGGGGG,TTTTTTTTTT"
            result.val == Channel.STOP
    }

    def 'should restrict samples to a single lane when the lane option is given' () {
        when:
            String SCRIPT = '''
                include { fromSampleSheet } from 'plugin/nf-fgbio'
                Channel.fromSampleSheet("src/test/resources/samplesheet-with-lanes.csv", lane: 2)
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
            result.val.sampleName == "Sample_Name_3"
            result.val.sampleName == "Sample_Name_4"
            result.val == Channel.STOP
    }


    def 'should import the plugin and construct a channel of samples from a sample sheet' () {
        when:
            String SCRIPT = '''
                include { fromSampleSheet } from 'plugin/nf-fgbio'
                Channel.fromSampleSheet("src/test/resources/samplesheet.csv")
            '''
        and:
            def result = new MockScriptRunner([:]).setScript(SCRIPT).execute()
        then:
		result.val.sampleName == "Sample_Name_1"
		result.val.sampleName == "Sample_Name_2"
		result.val.sampleName == "Sample_Name_3"
		result.val.sampleName == "Sample_Name_4"
		result.val.sampleName == "Sample_Name_5"
		result.val.sampleName == "Sample_Name_6"
		result.val.sampleName == "Sample_Name_7"
		result.val.sampleName == "Sample_Name_8"
		result.val.sampleName == "Sample_Name_9"
		result.val.sampleName == "Sample_Name_10"
		result.val.sampleName == "Sample_Name_11"
		result.val.sampleName == "Sample_Name_12"
		result.val == Channel.STOP
    }
}
