package com.suncli.groksocial.ai

/** Streaming linear resampling/downmix of signed 16-bit PCM. */
class PcmResampler(private val inputRate: Int, private val channels: Int, private val outputRate: Int = 16000) {
    init { require(inputRate in 8000..192000 && channels in 1..8 && outputRate in 8000..48000) }
    private var index = 0L
    private var next = 0.0
    private var previous = 0.0
    private val step = inputRate.toDouble()/outputRate
    fun convert(interleaved: ShortArray): ShortArray {
        require(interleaved.size % channels == 0)
        val out = ShortArray((interleaved.size.toDouble()/channels*outputRate/inputRate).toInt()+4)
        var count=0
        for (i in interleaved.indices step channels) {
            var sum=0
            for(j in 0 until channels) sum += interleaved[i+j].toInt()
            val current=sum.toDouble()/channels
            if(index==0L) previous=current
            while(next <= index.toDouble()) {
                val fraction=(next-(index-1)).coerceIn(0.0,1.0)
                out[count++]=(previous+(current-previous)*fraction).toInt().coerceIn(Short.MIN_VALUE.toInt(),Short.MAX_VALUE.toInt()).toShort()
                next += step
            }
            previous=current; index++
        }
        return out.copyOf(count)
    }
}
